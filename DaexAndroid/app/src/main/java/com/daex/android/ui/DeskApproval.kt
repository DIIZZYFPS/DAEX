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
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// A request from the desktop agent that waits for a person: what it wants, the diff or command
// behind it, and the answer. The card closes when the Portal says how it ended, not on our send.

/** What the user answered. `scope`: also every request of these kinds, from this `agent` or the `team`. */
internal data class ApprovalAnswer(
    val approve: Boolean,
    val always: Boolean = false,
    val scope: String? = null,
    /** The ones listed with it as well. */
    val alike: Boolean = false
)

@Composable
internal fun ApprovalCard(
    request: DeskApprovals.Request,
    more: Int,
    /** Others this one's answer may cover. */
    alike: List<DeskApprovals.Request>,
    /** Opens the session of the agent that asks; null when it's the one shown. */
    onOpen: (() -> Unit)?,
    onDecide: (ApprovalAnswer) -> Unit
) {
    val tones = DaexTheme.colors.tones
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(DaexTheme.colors.surface)
            .border(
                HAIRLINE_DP.dp,
                if (request.sensitive || request.isBudget) DaexTheme.colors.warning else hairline(),
                RoundedCornerShape(16.dp)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ApprovalHeading(request, more - alike.size, onOpen)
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
            if (request.kinds != null) KindChoices(request.kinds, request.worker != null, onDecide)
            if (alike.isNotEmpty()) Alike(alike, onDecide)
            ApprovalButtons(request, onDecide)
        }
    }
}

@Composable
private fun ApprovalHeading(request: DeskApprovals.Request, more: Int, onOpen: (() -> Unit)?) {
    val tones = DaexTheme.colors.tones
    val mono = DaexTheme.typography.mono.copy(color = tones.tool, fontSize = 12.sp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(
            text = when {
                request.isBudget -> "the agents' budget is used up"
                else -> request.worker?.let { "${it.name} asks" } ?: "approval"
            },
            style = mono.copy(color = if (request.worker != null) tones.white else tones.tool),
            modifier = Modifier.weight(1f)
        )
        if (request.sensitive) BasicText("sensitive", style = mono.copy(color = DaexTheme.colors.warning))
        if (more > 0) BasicText("$more more", style = mono)
        onOpen?.let {
            BasicText(
                "open ›",
                style = mono.copy(color = tones.soft),
                modifier = Modifier.clickable(onClick = it).padding(vertical = 6.dp)
            )
        }
    }
}

/** The same kind of request from others, each in full, and one answer for all of them. */
@Composable
private fun Alike(alike: List<DeskApprovals.Request>, onDecide: (ApprovalAnswer) -> Unit) {
    val tones = DaexTheme.colors.tones
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText("the same is waiting:", style = DaexTheme.typography.body2.copy(color = tones.tool, fontSize = 13.sp))
        alike.forEach {
            BasicText(
                listOfNotNull(it.worker?.name, it.summary).joinToString(": "),
                style = DaexTheme.typography.body2.copy(color = tones.soft, lineHeight = 19.sp)
            )
        }
        WordButton("approve all ${alike.size + 1}") { onDecide(ApprovalAnswer(approve = true, alike = true)) }
    }
}

/** Allow every request of these kinds, until the mode is switched on the desktop. */
@Composable
private fun KindChoices(kinds: String, ofTeam: Boolean, onDecide: (ApprovalAnswer) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(
            "or allow all $kinds, until the mode is switched:",
            style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.tones.tool, fontSize = 13.sp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WordButton(if (ofTeam) "from this agent" else "allow all") {
                onDecide(ApprovalAnswer(approve = true, scope = "agent"))
            }
            if (ofTeam) {
                WordButton("from the team") {
                    onDecide(ApprovalAnswer(approve = true, scope = "team"))
                }
            }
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
private fun ApprovalButtons(request: DeskApprovals.Request, onDecide: (ApprovalAnswer) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        WordButton(if (request.isBudget) "no more" else "deny") { onDecide(ApprovalAnswer(approve = false)) }
        Spacer(Modifier.weight(1f))
        // "always" allows exactly this file or command in this folder from now on.
        if (!request.sensitive && !request.isBudget) {
            WordButton("always") { onDecide(ApprovalAnswer(approve = true, always = true)) }
        }
        WordButton(if (request.isBudget) "go on" else "approve", strong = true) {
            onDecide(ApprovalAnswer(approve = true))
        }
    }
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
