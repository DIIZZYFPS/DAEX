package com.daex.android.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.Message
import com.daex.android.ui.theme.DaexTheme

// Speaker rows and work lines, shared by the conversation (MessageLine) and the chat list.

private val LabelColumnWidth = 60.dp

/** Marker prefixes stored in message content; the UI never shows them. */
const val SYSTEM_LOG_PREFIX = "[SYSTEM_LOG]:"
const val COMPACTION_PREFIX = "[CONTEXT COMPACTION]:"

/** A stored work line still running ends with "..."; the UI shows it without the dots. */
fun isWorkLineInProgress(content: String): Boolean = content.trimEnd().endsWith("...")

/**
 * The visible text of a work/system line: no marker, no trailing "...", and lowercase if it was
 * saved by an older version in ALL CAPS.
 */
fun workLineText(content: String): String {
    val text = content.removePrefix(SYSTEM_LOG_PREFIX).trim().removeSuffix("...").trimEnd()
    return if (text.any { it.isLetter() } && text == text.uppercase()) text.lowercase() else text
}

@Composable
fun SpeakerRow(
    label: String?,
    labelColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Box(modifier = Modifier.width(LabelColumnWidth)) {
            if (label != null) {
                BasicText(
                    text = label,
                    style = DaexTheme.typography.mono.copy(color = labelColor, fontSize = 11.sp, lineHeight = 22.sp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), content = content)
    }
}

/**
 * A run of consecutive work lines (tool steps, memory, compaction) shown as one dim line, the
 * latest, which expands to every step. While the latest is still running it is Icarus's live
 * line, in his colour.
 */
@Composable
fun WorkLines(messages: List<Message>, modifier: Modifier = Modifier) {
    if (messages.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val latest = messages.last()
    val live = isWorkLineInProgress(latest.content)
    val canExpand = messages.size > 1
    val tones = DaexTheme.colors.tones

    SpeakerRow(label = null, labelColor = Color.Unspecified, modifier = modifier) {
        Column(modifier = if (canExpand) Modifier.clickable { expanded = !expanded } else Modifier) {
            if (expanded) {
                messages.dropLast(1).forEach { WorkLineText(workLineText(it.content), tones.dim) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                WorkLineText(
                    text = workLineText(latest.content),
                    color = if (live) DaexTheme.colors.icarus else tones.dim,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (canExpand) {
                    BasicText(
                        text = if (expanded) "  less" else "  ${messages.size} steps",
                        style = DaexTheme.typography.mono.copy(color = tones.hint, fontSize = 11.sp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun WorkLineText(text: String, color: Color, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        style = DaexTheme.typography.mono.copy(color = color, fontSize = 12.sp, lineHeight = 18.sp),
        modifier = modifier.padding(vertical = 1.dp)
    )
}
