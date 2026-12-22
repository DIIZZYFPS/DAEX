package com.daex.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskChat
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DeskSession
import com.daex.android.framework.desk.DeskSessions
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.DeskViewModel

/** The desktop's sessions: what waits for you, what is being worked on, and the rest. */
@Composable
internal fun DeskChats(deskViewModel: DeskViewModel, onClose: () -> Unit) {
    val sessions by deskViewModel.sessions.collectAsState()
    val current by deskViewModel.sessionId.collectAsState()
    val link by deskViewModel.link.collectAsState()
    var query by remember { mutableStateOf("") }
    val sections = remember(sessions, current, query) {
        DeskSessions.sections(sessions.orEmpty(), current, query)
    }
    val open = { id: String ->
        deskViewModel.open(id)
        onClose()
    }
    val warn = DaexTheme.colors.warning
    val plain = DaexTheme.colors.tones.tool
    Column {
        NewChatRow(enabled = link is DeskLink.Following, onClick = {
            deskViewModel.startNew()
            onClose()
        })
        SearchField(query, "search sessions") { query = it }
        LazyColumn(modifier = Modifier.weight(1f)) {
            chats("needs you", warn, sections.needsYou, current, open)
            chats("working", plain, sections.working, current, open)
            chats("recent", plain, sections.recent, current, open)
            if (sections.isEmpty) {
                item {
                    SidebarNote(
                        when {
                            query.isNotBlank() -> "no session is called that"
                            sessions == null -> "the desktop's sessions show here once it's connected"
                            else -> "nothing was asked on the desktop yet"
                        }
                    )
                }
            }
        }
    }
}

private fun LazyListScope.chats(
    label: String,
    color: Color,
    chats: List<DeskChat>,
    current: String?,
    onOpen: (String) -> Unit
) {
    if (chats.isEmpty()) return
    item(key = label) { SectionLabel(label, Modifier.padding(horizontal = 12.dp), color) }
    items(chats, key = { it.session.id }) { ChatWithAgents(it, current, onOpen, Modifier.animateItem()) }
}

/** A chat and, under it, its agents: at once when one of them matters now, else behind a count. */
@Composable
private fun ChatWithAgents(
    chat: DeskChat,
    current: String?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val here = chat.session.id == current || chat.agents.any { it.id == current }
    val matters = here || chat.agents.any { it.needsYou || it.isWorking }
    var expanded by rememberSaveable(chat.session.id, matters) { mutableStateOf(matters) }
    Column(modifier) {
        SessionRow(chat.session, chat.session.id == current, onOpen = { onOpen(chat.session.id) })
        if (chat.agents.isEmpty()) return@Column
        val count = if (chat.agents.size == 1) "1 agent" else "${chat.agents.size} agents"
        BasicText(
            text = count + if (expanded) "  ▴" else "  ▾",
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.tool, fontSize = 12.sp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(start = 32.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)
        )
        AnimatedVisibility(visible = expanded) {
            Row(modifier = Modifier.height(IntrinsicSize.Min).padding(start = 17.dp)) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(hairline()))
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    chat.agents.forEach { agent ->
                        SessionRow(
                            session = agent,
                            here = agent.id == current,
                            onOpen = { onOpen(agent.id) },
                            // A lead's own agents stand under it.
                            modifier = Modifier.padding(start = if (chat.isUnderLead(agent)) 16.dp else 0.dp),
                            waits = DeskSessions.waitsForAgents(agent, chat.agents)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: DeskSession,
    here: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    waits: Boolean = false
) {
    val tones = DaexTheme.colors.tones
    Row(
        modifier = modifier
            .sidebarRow(here)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Box(Modifier.width(20.dp).height(20.dp), contentAlignment = Alignment.CenterStart) { StateMark(session) }
        Column(modifier = Modifier.weight(1f)) {
            BasicText(
                text = session.label(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = DaexTheme.typography.body1.copy(color = if (here) tones.white else tones.body, fontSize = 15.sp)
            )
            BasicText(
                text = session.standing(System.currentTimeMillis(), waits),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = DaexTheme.typography.mono.copy(
                    color = if (session.needsYou) DaexTheme.colors.warning else tones.tool,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            )
        }
    }
}

/** Filled while it works, a warning while it waits for you, a faint ring when it's free. */
@Composable
internal fun StateMark(session: DeskSession) {
    val color = when {
        session.needsYou -> DaexTheme.colors.warning
        session.isWorking -> DaexTheme.colors.icarus
        else -> DaexTheme.colors.tones.faint
    }
    // It breathes while it works.
    val breath = if (session.isWorking) {
        rememberInfiniteTransition("work")
            .animateFloat(1f, BREATH_LOW, infiniteRepeatable(tween(BREATH_MS), RepeatMode.Reverse), "breath").value
    } else {
        1f
    }
    Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = breath)))
}

private const val BREATH_LOW = 0.3f
private const val BREATH_MS = 900

/** Which desktop this is and whether it's reached; tap to switch or add one. */
@Composable
internal fun DeskAddressRow(deskViewModel: DeskViewModel, onClose: () -> Unit) {
    val link by deskViewModel.link.collectAsState()
    val address by deskViewModel.address.collectAsState()
    val saved by deskViewModel.savedAddresses.collectAsState()
    val tones = DaexTheme.colors.tones
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) {
                deskViewModel.editAddress(true)
                onClose()
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp)
    ) {
        Box(Modifier.width(20.dp)) { Box(Modifier.size(7.dp).clip(CircleShape).background(linkColor(link))) }
        BasicText(
            text = "${address.substringBefore('.').ifBlank { "desktop" }} · ${linkWord(link)}",
            style = DaexTheme.typography.mono.copy(color = tones.tool, fontSize = 12.sp),
            modifier = Modifier.weight(1f)
        )
        BasicText(
            if (saved.size > 1) "switch" else "change",
            style = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 12.sp)
        )
    }
}

/** A chat by its first question; an agent by its name. */
internal fun DeskSession.label(): String = when {
    isLead -> "$name, lead"
    isAgent -> name
    else -> title.ifBlank { "new chat" }
}

/** What it's at, or what and how long ago it was. */
internal fun DeskSession.standing(nowMs: Long, waits: Boolean = false): String = when {
    needsYou -> "needs you: $waiting"
    waits -> "waits for its agents"
    isWorking -> doing.ifBlank { "thinking" }
    isAgent -> "${ago(active, nowMs)} · $title"
    else -> "${ago(active, nowMs)} · ${project ?: "no project"}"
}

private const val MS = 1_000L
private const val MINUTE = 60L
private const val HOUR = 3_600L
private const val DAY = 86_400L

internal fun ago(atSeconds: Double, nowMs: Long): String {
    val seconds = nowMs / MS - atSeconds.toLong()
    return when {
        seconds < MINUTE -> "now"
        seconds < HOUR -> "${seconds / MINUTE}m"
        seconds < DAY -> "${seconds / HOUR}h"
        else -> "${seconds / DAY}d"
    }
}
