package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.daex.android.framework.Message
import com.daex.android.framework.desk.DeskApprovals
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DeskSession
import com.daex.android.framework.desk.called
import com.daex.android.ui.components.ChatTopBar
import com.daex.android.ui.components.MessageLine
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.WorkLines
import com.daex.android.ui.components.pageTransition
import com.daex.android.ui.icarus.ICARUS_DOT_DP
import com.daex.android.ui.icarus.IcarusMood
import com.daex.android.ui.icarus.rememberIcarusArt
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val FIGURE_ALPHA_EMPTY = 0.55f
private const val FIGURE_ALPHA_TALKING = 0.3f

/**
 * The Desk: ICARUS on the desktop and the agents he works with, followed over the Portal. One
 * session at a time, as a conversation (speaker column, dim work lines, one live line while he
 * works), and the project's team chat beside it. The sidebar has the other sessions.
 */
@Suppress("FunctionNaming", "LongParameterList")
@Composable
fun DeskScreen(
    deskViewModel: DeskViewModel,
    ttsViewModel: TtsViewModel,
    isAuraEnabled: Boolean,
    sidebarOpen: Boolean,
    onPlace: (Place) -> Unit,
    onMenu: () -> Unit,
    audioSessionViewModel: AudioSessionViewModel? = null
) {
    val link by deskViewModel.link.collectAsState()
    val messages by deskViewModel.messages.collectAsState()
    val isBusy by deskViewModel.isBusy.collectAsState()
    val teamShown by deskViewModel.teamShown.collectAsState()
    val editing by deskViewModel.editingAddress.collectAsState()

    // Follow the desktop only while this screen is open; it keeps working while we're away.
    DisposableEffect(Unit) {
        deskViewModel.start()
        onDispose { deskViewModel.pause() }
    }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { deskViewModel.watchSessions() }
    }
    if (!sidebarOpen) DeskBack(deskViewModel, editing, teamShown, onPlace)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .icarusBehind(isAuraEnabled, working = isBusy, quiet = messages.isNotEmpty() || teamShown)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        ChatTopBar(
            place = Place.DESK,
            onPlace = onPlace,
            onMenu = onMenu,
            onNew = deskViewModel::startNew,
            canStartNew = link is DeskLink.Following
        )
        val address by deskViewModel.address.collectAsState()
        val reaching = address.isNotBlank() && (link == DeskLink.Off || link is DeskLink.Connecting)
        if (!editing && messages.isEmpty() && reaching) {
            Reaching(Modifier.weight(1f))
        } else if (editing || (link !is DeskLink.Following && messages.isEmpty())) {
            DeskConnect(deskViewModel, link, editing)
        } else {
            DeskContextBar(deskViewModel)
            AnimatedContent(
                targetState = teamShown,
                modifier = Modifier.weight(1f),
                transitionSpec = { pageTransition(deeper = targetState) },
                label = "chat or team"
            ) { team ->
                if (team) DeskTeamChat(deskViewModel) else DeskConversationPane(deskViewModel, ttsViewModel)
            }
            LinkNote(link)
            PendingApproval(deskViewModel)
            DeskComposer(deskViewModel, link is DeskLink.Following, isBusy, teamShown, audioSessionViewModel)
        }
    }
}

/** The moment before the desktop answers; the form is for when it doesn't. */
@Composable
private fun Reaching(modifier: Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BasicText(
            "reaching the desktop",
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.tool, fontSize = 13.sp)
        )
    }
}

/** Back undoes the last step: the address panel, the team chat, an agent's session, the desk. */
@Composable
private fun DeskBack(deskViewModel: DeskViewModel, editing: Boolean, teamShown: Boolean, onPlace: (Place) -> Unit) {
    val standing by deskViewModel.standing.collectAsState()
    BackHandler {
        val parent = standing.parent
        when {
            editing -> deskViewModel.editAddress(false)
            teamShown -> deskViewModel.showTeam(false)
            parent != null -> deskViewModel.open(parent)
            else -> onPlace(Place.PHONE)
        }
    }
}

@Composable
private fun DeskConnect(deskViewModel: DeskViewModel, link: DeskLink, editing: Boolean) {
    val address by deskViewModel.address.collectAsState()
    val saved by deskViewModel.savedAddresses.collectAsState()
    val discovered by deskViewModel.discoveredDesks.collectAsState()
    DisposableEffect(Unit) {
        deskViewModel.startDiscovery()
        onDispose { deskViewModel.stopDiscovery() }
    }
    DeskConnectPanel(
        link = link,
        address = address,
        savedAddresses = saved,
        discoveredDesks = discovered,
        onConnect = deskViewModel::setAddress,
        onRemoveSaved = deskViewModel::removeAddress,
        onCancel = if (editing) ({ deskViewModel.editAddress(false) }) else null
    )
}

/** With its agent called by its task. */
private fun DeskApprovals.Request.titled(sessions: List<DeskSession>) =
    copy(worker = worker?.let { it.copy(name = sessions.called(it.session, it.name)) })

/** The oldest request waiting for a person, if any; the rest wait behind it. */
@Composable
private fun PendingApproval(deskViewModel: DeskViewModel) {
    val approvals by deskViewModel.approvals.collectAsState()
    val alike by deskViewModel.alike.collectAsState()
    val sessions by deskViewModel.sessions.collectAsState()
    AnimatedContent(
        targetState = approvals.firstOrNull(),
        contentKey = { it?.id },
        transitionSpec = {
            (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { it / 2 })
        },
        label = "approval"
    ) { request ->
        if (request == null) return@AnimatedContent
        ApprovalCard(
            request = request.titled(sessions.orEmpty()),
            more = approvals.size - 1,
            alike = alike.map { it.titled(sessions.orEmpty()) },
            onOpen = request.worker?.let { worker -> { deskViewModel.open(worker.session) } }
        ) { answer ->
            val ids = listOf(request.id) + if (answer.alike) alike.map { it.id } else emptyList()
            ids.forEach { deskViewModel.decide(it, answer.approve, answer.always, answer.scope) }
        }
    }
}

/** Icarus behind the conversation, as in the on-device chat: working while the desktop works. */
@Composable
private fun Modifier.icarusBehind(enabled: Boolean, working: Boolean, quiet: Boolean): Modifier {
    val icarus = rememberIcarusArt(running = enabled)
    SideEffect { icarus?.mood = IcarusMood(working = working, burn = 0f, voice = false) }
    val ramp = DaexTheme.colors.ramp
    val burn = DaexTheme.colors.burn
    val alpha = if (quiet) FIGURE_ALPHA_TALKING else FIGURE_ALPHA_EMPTY
    return drawBehind {
        if (enabled && icarus != null) {
            icarus.frame.longValue
            icarus.draw(this, ramp, burn, alpha, ICARUS_DOT_DP.dp.toPx())
        }
    }
}

@Composable
internal fun linkColor(link: DeskLink): Color = when (link) {
    is DeskLink.Following -> DaexTheme.colors.ramp[2]
    is DeskLink.Connecting, is DeskLink.Retrying -> DaexTheme.colors.tones.dim
    is DeskLink.Refused -> DaexTheme.colors.warning
    DeskLink.Off -> DaexTheme.colors.tones.faint
}

internal fun linkWord(link: DeskLink): String = when (link) {
    is DeskLink.Following -> "following"
    is DeskLink.Connecting -> "connecting"
    is DeskLink.Retrying -> "reconnecting"
    is DeskLink.Refused -> "waiting on the desktop"
    DeskLink.Off -> "not connected"
}

/** Under the conversation when the link is down: what happened, quietly. */
@Composable
private fun LinkNote(link: DeskLink) {
    val text = when (link) {
        is DeskLink.Retrying -> "lost the desktop (${link.reason}), reconnecting"
        is DeskLink.Refused -> link.message
        is DeskLink.Connecting -> "connecting to ${link.address.host}"
        else -> return
    }
    SelectionContainer {
        BasicText(
            text = text,
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.tool, fontSize = 12.sp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DeskConversationPane(deskViewModel: DeskViewModel, ttsViewModel: TtsViewModel) {
    val messages by deskViewModel.messages.collectAsState()
    val standing by deskViewModel.standing.collectAsState()
    val session by deskViewModel.sessionId.collectAsState()
    val speakingId by ttsViewModel.speakingMessageId.collectAsState()
    val rows = remember(messages) { grouped(messages) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = rows.size)
    @Suppress("DEPRECATION")
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val tick = com.daex.android.ui.components.LocalTick.current
    StickToEnd(listState, session)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        if (rows.isEmpty()) {
            item {
                BasicText(
                    text = "ask ICARUS anything",
                    style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.tones.tool),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                )
            }
        }
        items(rows) { group ->
            val msg = group.first()
            if (msg.role == "system") {
                WorkLines(group)
            } else {
                MessageLine(
                    message = msg,
                    isSpeaking = speakingId == msg.id,
                    onSpeak = if (msg.role == "model") {
                        { ttsViewModel.speakMessage(msg) }
                    } else {
                        null
                    },
                    onCopy = if (msg.content.isNotBlank()) {
                        {
                            tick()
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(msg.content))
                        }
                    } else {
                        null
                    },
                    speaker = standing.speakers[msg.id]
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

/** Consecutive work lines as one group, which WorkLines shows as a single line. */
private fun grouped(messages: List<Message>): List<List<Message>> {
    val groups = mutableListOf<List<Message>>()
    for (m in messages) {
        val last = groups.lastOrNull()
        if (m.role == "system" && last != null && last.first().role == "system") {
            groups[groups.lastIndex] = last + m
        } else {
            groups += listOf(m)
        }
    }
    return groups
}

/** Keeps a list at its end as it grows, unless the user dragged it up to read. */
@Composable
internal fun StickToEnd(state: LazyListState, subject: Any?) {
    LaunchedEffect(state, subject) {
        var stick = true
        // Only a drag may let go of the end: while a session is replayed the list also outgrows
        // the scrolling done here.
        launch {
            state.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().collect {
                stick = false
                snapshotFlow { state.isScrollInProgress }.first { !it }
                stick = !state.canScrollForward
            }
        }
        snapshotFlow { state.layoutInfo.totalItemsCount to state.canScrollForward }.collect { (count, more) ->
            if (stick && more) state.scrollToItem(count - 1)
        }
    }
}
