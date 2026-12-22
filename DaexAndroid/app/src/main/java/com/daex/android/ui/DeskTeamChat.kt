package com.daex.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskParty
import com.daex.android.framework.desk.DeskSession
import com.daex.android.framework.desk.DeskSessions
import com.daex.android.framework.desk.DeskTeamMessage
import com.daex.android.framework.desk.titled
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.DeskViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The team chat of the open project, as the TUI's /team shows it: who is on the project, and what
// they, Icarus and you said to each other. A name opens the session that holds the rest.

@Composable
internal fun DeskTeamChat(deskViewModel: DeskViewModel) {
    val messages by deskViewModel.teamMessages.collectAsState()
    val sessions by deskViewModel.sessions.collectAsState()
    val project by deskViewModel.project.collectAsState()
    val team = remember(sessions, project.root) { DeskSessions.team(sessions.orEmpty(), project.root) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = messages.size)
    StickToEnd(listState, project.root)
    Column {
        if (team.isNotEmpty()) {
            Roster(team, deskViewModel::open)
            val current by deskViewModel.sessionId.collectAsState()
            val spent = remember(sessions, current) { DeskSessions.spending(sessions.orEmpty(), current) }
            if (spent.isNotBlank()) Spent(spent)
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (messages.isEmpty()) {
                item {
                    BasicText(
                        "nothing was said on this project yet. Tasks, questions and updates from agents appear here.",
                        style = DaexTheme.typography.body1.copy(
                            color = DaexTheme.colors.tones.tool,
                            lineHeight = 22.sp
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                    )
                }
            }
            items(messages, key = { it.id }) { message ->
                TeamLine(message.titled(sessions.orEmpty())) { party ->
                    val session = party.session ?: return@TeamLine
                    // An agent whose session was erased is still named here.
                    if (sessions.orEmpty().any { it.id == session }) deskViewModel.open(session)
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

/** What the chat's agents used so far; with a budget, of how much. */
@Composable
private fun Spent(text: String) {
    BasicText(
        "agents used $text",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.tool),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
    )
}

/** Who is on the project and what each is at; those that need you first. */
@Composable
private fun Roster(team: List<DeskSession>, onOpen: (String) -> Unit) {
    val tones = DaexTheme.colors.tones
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        items(team, key = { it.id }) { agent ->
            val shape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .clip(shape)
                    .background(DaexTheme.colors.surface.copy(alpha = 0.7f))
                    .border(HAIRLINE_DP.dp, if (agent.needsYou) DaexTheme.colors.warning else hairline(), shape)
                    .clickable(role = Role.Button) { onOpen(agent.id) }
                    .heightIn(min = 48.dp)
                    .widthIn(max = 220.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    StateMark(agent)
                    BasicText(
                        agent.title.ifBlank { agent.name },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = DaexTheme.typography.mono.copy(color = tones.white)
                    )
                }
                // What @ calls it.
                if (agent.title.isNotBlank()) {
                    BasicText(
                        agent.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = DaexTheme.typography.mono.copy(color = tones.soft, lineHeight = 18.sp)
                    )
                }
                BasicText(
                    text = agent.atWork(DeskSessions.waitsForAgents(agent, team)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = DaexTheme.typography.mono.copy(
                        color = if (agent.needsYou) DaexTheme.colors.warning else tones.tool,
                        lineHeight = 18.sp
                    )
                )
            }
        }
    }
}

private fun DeskSession.atWork(waits: Boolean): String = when {
    needsYou -> "needs you: $waiting"
    waits -> "waits for its agents"
    isWorking -> doing.ifBlank { "thinking" }
    else -> "free · ${ago(active, System.currentTimeMillis())}"
}

private const val FOLDED_LINES = 6

@Composable
private fun TeamLine(message: DeskTeamMessage, onOpen: (DeskParty) -> Unit) {
    val tones = DaexTheme.colors.tones
    var unfolded by rememberSaveable(message.id) { mutableStateOf(false) }
    var folds by remember(message.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = folds || unfolded) { unfolded = !unfolded }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        TeamHeading(message, onOpen)
        BasicText(
            text = remember(message.text) { plain(message.text) },
            maxLines = if (unfolded) Int.MAX_VALUE else FOLDED_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!unfolded) folds = it.hasVisualOverflow },
            style = DaexTheme.typography.body1.copy(
                color = if (message.from.isUser) tones.soft else tones.white,
                fontSize = 15.sp,
                lineHeight = 22.sp
            )
        )
        val foot = listOfNotNull(
            when {
                unfolded -> "less"
                folds -> "more"
                else -> null
            },
            message.files.takeIf { it > 0 }?.let { if (it == 1) "1 file changed" else "$it files changed" }
        )
        if (foot.isNotEmpty()) {
            BasicText(
                foot.joinToString(" · "),
                modifier = Modifier.padding(top = 4.dp),
                style = DaexTheme.typography.mono.copy(color = tones.tool)
            )
        }
    }
}

/** "Icarus gives Fix the login test a task · 14:02". Tapping it opens the agent's session. */
@Composable
private fun TeamHeading(message: DeskTeamMessage, onOpen: (DeskParty) -> Unit) {
    val colors = DaexTheme.colors
    val quiet = SpanStyle(color = colors.tones.tool)
    val line = buildAnnotatedString {
        fun name(party: DeskParty) = withStyle(
            SpanStyle(color = if (party.isIcarus) colors.icarus else colors.tones.white)
        ) { append(party.called()) }
        name(message.from)
        val (does, after) = says(message)
        withStyle(if (message.waitsForUser) SpanStyle(color = colors.warning) else quiet) { append(" $does ") }
        name(message.to)
        if (after.isNotEmpty()) {
            withStyle(if (message.kind == "blocked") SpanStyle(color = colors.warning) else quiet) { append(" $after") }
        }
        withStyle(SpanStyle(color = colors.tones.dim)) { append("  ${clock(message.at)}") }
    }
    val agent = listOf(message.from, message.to).firstOrNull { !it.isUser && !it.isIcarus && it.session != null }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .clickable(enabled = agent != null, role = Role.Button) { agent?.let(onOpen) }
            .heightIn(min = 32.dp)
    ) {
        BasicText(line, style = DaexTheme.typography.mono.copy(fontSize = 12.sp, lineHeight = 17.sp))
    }
}

private const val TITLE_CHARS = 32

private fun DeskParty.called(): String = when {
    isUser -> "you"
    isIcarus -> "Icarus"
    title.length > TITLE_CHARS -> title.take(TITLE_CHARS - 1).trimEnd() + "…"
    else -> title
}

/** The heading as a sentence: what the sender does, and the rest after who it's to. */
internal fun says(message: DeskTeamMessage): Pair<String, String> {
    val (does, after) = when (message.kind) {
        "handoff" -> "gives" to "a task"
        "ask" -> (if (message.approval) "waits for" else "asks") to ""
        "reply" -> "answers" to ""
        "done" -> "tells" to "it is done"
        "blocked" -> "tells" to "it could not finish"
        else -> "tells" to ""
    }
    return (if (message.from.isUser) does.removeSuffix("s") else does) to after
}

private val HEADING = Regex("""(?m)^#{1,6}\s+""")
private val BLANK_LINES = Regex("""\n\s*\n+""")

/** A short message that was cut out of a Markdown reply, without its marks and empty lines. */
internal fun plain(text: String): String =
    text.replace(HEADING, "").replace("**", "").replace(BLANK_LINES, "\n").trim()

/** The time today, the day and time before that. */
private fun clock(at: String): String = runCatching {
    val local = Instant.parse(at).atZone(ZoneId.systemDefault())
    val pattern = if (local.toLocalDate() == LocalDate.now()) "HH:mm" else "d MMM HH:mm"
    local.format(DateTimeFormatter.ofPattern(pattern))
}.getOrDefault("")
