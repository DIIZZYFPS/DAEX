package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskConversation
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DeskProjects
import com.daex.android.framework.desk.DeskSession
import com.daex.android.ui.components.Choices
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.daex.android.ui.viewmodels.DeskViewModel

// Under the Desk's top bar: which session this is, the project open in it and what the agent may
// do, the way back from an agent to its chat, and the switch to the project's team chat.

@Composable
internal fun DeskContextBar(deskViewModel: DeskViewModel) {
    val sessions by deskViewModel.sessions.collectAsState()
    val current by deskViewModel.sessionId.collectAsState()
    val standing by deskViewModel.standing.collectAsState()
    val project by deskViewModel.project.collectAsState()
    val teamShown by deskViewModel.teamShown.collectAsState()
    val link by deskViewModel.link.collectAsState()
    val session = sessions?.firstOrNull { it.id == current }
    var choosing by rememberSaveable(current) { mutableStateOf(false) }
    // Others' agents work in the project they were given, so only a chat's can be switched.
    val canChoose = project.supported && project.listed.isNotEmpty() && standing.agent == null
    LaunchedEffect(teamShown, current, canChoose) { choosing = false }
    BackHandler(enabled = choosing && canChoose) { choosing = false }

    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 6.dp)) {
        standing.parent?.let { parent ->
            BackToChat(sessions?.firstOrNull { it.id == parent }) { deskViewModel.open(parent) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = canChoose, role = Role.Button) { choosing = !choosing }
                    .padding(vertical = 6.dp)
            ) {
                ContextTitle(if (teamShown) "team chat" else title(session, standing))
                val readsOnly = (link as? DeskLink.Following)?.hello?.readsOnly == true
                ContextLine(facts(session, project, standing.mode, readsOnly) + if (canChoose) "  ▾" else "")
            }
            if (project.root != null) {
                Choices(listOf(false to "chat", true to "team"), teamShown, deskViewModel::showTeam)
            }
        }
        AnimatedVisibility(visible = choosing && canChoose) {
            ProjectChoices(project) { name ->
                choosing = false
                if (name != project.open) deskViewModel.openProject(name)
            }
        }
    }
}

private fun title(session: DeskSession?, standing: DeskViewModel.Standing): String = when {
    session != null && session.isAgent -> session.title.ifBlank { session.name }
    standing.agent != null -> standing.agent
    else -> session?.title?.ifBlank { null } ?: "new chat"
}

private fun facts(
    session: DeskSession?,
    project: DeskProjects.State,
    mode: String?,
    readsOnly: Boolean
): String = listOfNotNull(
    session?.takeIf { it.isAgent && it.title.isNotBlank() }?.name,
    project.label ?: "no project".takeIf { project.supported },
    // Icarus may only read himself and still hand work to agents, so the mode says more.
    mode?.let(DeskConversation::modeWords) ?: DesignTokens.Words.READ_ONLY.takeIf { readsOnly }
).joinToString(" · ")

@Composable
private fun BackToChat(chat: DeskSession?, onClick: () -> Unit) {
    BasicText(
        text = "‹ " + (chat?.title?.ifBlank { null } ?: "back to the chat"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.soft, fontSize = 12.sp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp)
    )
}

@Composable
private fun ContextTitle(text: String) {
    BasicText(
        text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.tones.white, fontSize = 15.sp)
    )
}

@Composable
private fun ContextLine(text: String) {
    BasicText(
        text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = DaexTheme.typography.mono.copy(
            color = DaexTheme.colors.tones.tool,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    )
}

/** The projects that may be opened here, or none. Everyone following this session sees the change. */
@Composable
private fun ProjectChoices(project: DeskProjects.State, onChoose: (String?) -> Unit) {
    Group(Modifier.padding(top = 4.dp, bottom = 6.dp)) {
        (project.listed.map { it.name } + null).forEach { name ->
            val open = name == project.open
            ListRow(
                title = name ?: "no project",
                modifier = Modifier.selectable(selected = open, role = Role.RadioButton) { onChoose(name) }
            ) { LitDot(open) }
        }
    }
}
