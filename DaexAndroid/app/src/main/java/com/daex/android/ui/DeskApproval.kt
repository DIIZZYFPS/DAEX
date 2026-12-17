package com.daex.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskApprovals
import com.daex.android.ui.theme.DaexTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// A request from the desktop agent that waits for a person: what it wants, the diff or command
// behind it, and the answer. The card closes when the Portal says how it ended, not on our send.

@Composable
internal fun ApprovalCard(
    request: DeskApprovals.Request,
    more: Int,
    onDecide: (approve: Boolean, always: Boolean) -> Unit
) {
    val tones = DaexTheme.colors.tones
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(DaexTheme.colors.surface)
            .border(1.dp, if (request.sensitive) DaexTheme.colors.warning else tones.faint, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ApprovalHeading(request, more)
        BasicText(request.summary, style = DaexTheme.typography.body1.copy(color = tones.white))
        if (request.detail.isNotBlank()) ApprovalDetail(request.detail)
        expiryLine(request.expires)?.let {
            BasicText(it, style = DaexTheme.typography.mono.copy(color = tones.hint, fontSize = 11.sp))
        }
        request.problem?.let {
            SelectionContainer {
                BasicText(
                    it,
                    style = DaexTheme.typography.mono.copy(
                        color = DaexTheme.colors.warning,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                )
            }
        }
        if (request.sent) {
            BasicText(
                "sent · waiting for the desktop",
                style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp)
            )
        } else {
            ApprovalButtons(offerAlways = !request.sensitive, onDecide = onDecide)
        }
    }
}

@Composable
private fun ApprovalHeading(request: DeskApprovals.Request, more: Int) {
    val tones = DaexTheme.colors.tones
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText("approval", style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp))
        Spacer(Modifier.padding(horizontal = 4.dp))
        BasicText(
            if (request.sensitive) "sensitive · ${request.tool}" else request.tool,
            style = DaexTheme.typography.mono.copy(
                color = if (request.sensitive) DaexTheme.colors.warning else tones.faint,
                fontSize = 11.sp
            ),
            modifier = Modifier.weight(1f)
        )
        if (more > 0) {
            BasicText("$more more waiting", style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp))
        }
    }
}

/** The diff, new file or command, unwrapped like a terminal and scrollable both ways. */
@Composable
private fun ApprovalDetail(detail: String) {
    val tones = DaexTheme.colors.tones
    val text = remember(detail, tones) { diffColored(detail, tones.white, tones.faint, tones.dim, tones.soft) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = DETAIL_MAX_DP.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(DaexTheme.colors.background)
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState())
            .padding(10.dp)
    ) {
        BasicText(
            text,
            softWrap = false,
            style = DaexTheme.typography.mono.copy(fontSize = 12.sp, lineHeight = 16.sp)
        )
    }
}

@Composable
private fun ApprovalButtons(offerAlways: Boolean, onDecide: (approve: Boolean, always: Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ApprovalButton("deny", filled = false) { onDecide(false, false) }
        Spacer(Modifier.weight(1f))
        // "always" allows exactly this file or command in this folder from now on.
        if (offerAlways) ApprovalButton("always", filled = false) { onDecide(true, true) }
        ApprovalButton("approve", filled = true) { onDecide(true, false) }
    }
}

@Composable
private fun ApprovalButton(label: String, filled: Boolean, onClick: () -> Unit) {
    val colors = DaexTheme.colors
    BasicText(
        text = label,
        style = DaexTheme.typography.mono.copy(
            color = if (filled) colors.onPrimary else colors.tones.white,
            fontSize = 13.sp
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (filled) colors.primary else colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

private fun diffColored(detail: String, added: Color, removed: Color, hunk: Color, plain: Color): AnnotatedString =
    buildAnnotatedString {
        detail.lines().forEachIndexed { i, line ->
            if (i > 0) append('\n')
            val color = when {
                line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@") -> hunk
                line.startsWith("+") -> added
                line.startsWith("-") -> removed
                else -> plain
            }
            withStyle(SpanStyle(color = color)) { append(line) }
        }
    }

/** "answer by 10:30, or it counts as no", in the phone's time zone. */
private fun expiryLine(expires: String): String? = runCatching {
    val local = Instant.parse(expires).atZone(ZoneId.systemDefault())
    "answer by ${local.format(DateTimeFormatter.ofPattern("HH:mm"))}, or it counts as no"
}.getOrNull()

private const val DETAIL_MAX_DP = 220
