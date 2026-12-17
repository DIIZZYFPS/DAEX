package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.Message
import com.daex.android.framework.desk.DeskApprovals
import com.daex.android.framework.desk.DeskLink
import com.daex.android.ui.components.MessageLine
import com.daex.android.ui.components.WorkLines
import com.daex.android.ui.icarus.ICARUS_DOT_DP
import com.daex.android.ui.icarus.IcarusMood
import com.daex.android.ui.icarus.rememberIcarusArt
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.TtsViewModel

private const val FIGURE_ALPHA_EMPTY = 0.55f
private const val FIGURE_ALPHA_TALKING = 0.3f

/**
 * The Desk conversation: ICARUS on the desktop, followed over the Portal. It looks like the TUI:
 * speaker column, dim work lines, plain-text answers, one live line while he works.
 */
@Composable
fun DeskScreen(
    deskViewModel: DeskViewModel,
    ttsViewModel: TtsViewModel,
    isAuraEnabled: Boolean,
    onBack: () -> Unit
) {
    val link by deskViewModel.link.collectAsState()
    val messages by deskViewModel.messages.collectAsState()
    val isBusy by deskViewModel.isBusy.collectAsState()
    val address by deskViewModel.address.collectAsState()
    val speakingId by ttsViewModel.speakingMessageId.collectAsState()
    val approvals by deskViewModel.approvals.collectAsState()

    // Follow the desktop only while this screen is open; it keeps working while we're away.
    DisposableEffect(Unit) {
        deskViewModel.start()
        onDispose { deskViewModel.pause() }
    }
    // The address panel over the chat, opened from the header's status line.
    var editing by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (editing) editing = false else onBack() }
    val connect = { input: String -> deskViewModel.setAddress(input).also { if (it == null) editing = false } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .icarusBehind(isAuraEnabled, working = isBusy, quiet = messages.isNotEmpty())
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            DeskHeader(link, onBack, onNew = deskViewModel::newConversation, onEdit = { editing = !editing })
            Box(modifier = Modifier.weight(1f)) {
                val following = link as? DeskLink.Following
                if (editing || (following == null && messages.isEmpty())) {
                    DeskConnectPanel(
                        link = link,
                        address = address,
                        onConnect = { connect(it) },
                        onCancel = if (editing) ({ editing = false }) else null
                    )
                } else {
                    DeskConversationList(
                        messages = messages,
                        header = { following?.let { DeskProjectLine(it.hello, deskViewModel) } },
                        speakingId = speakingId,
                        onSpeak = { ttsViewModel.speakMessage(it, isLiveVoiceActive = false) }
                    )
                }
            }
            if (link !is DeskLink.Following && messages.isNotEmpty()) {
                LinkNote(link)
            }
            PendingApproval(approvals, onDecide = deskViewModel::decide)
            DeskInput(
                enabled = link is DeskLink.Following,
                isBusy = isBusy,
                onSend = deskViewModel::send,
                onStop = deskViewModel::stop
            )
        }
    }
}

/** The oldest request waiting for a person, if any; the rest wait behind it. */
@Composable
private fun PendingApproval(
    approvals: List<DeskApprovals.Request>,
    onDecide: (id: String, approve: Boolean, always: Boolean) -> Unit
) {
    val request = approvals.firstOrNull() ?: return
    ApprovalCard(request, more = approvals.size - 1) { approve, always -> onDecide(request.id, approve, always) }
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
private fun DeskHeader(link: DeskLink, onBack: () -> Unit, onNew: () -> Unit, onEdit: () -> Unit) {
    val tones = DaexTheme.colors.tones
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = "‹ on device",
            style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp),
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 6.dp)
        )
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                text = "DAEX",
                style = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 16.sp, letterSpacing = 3.sp)
            )
            // Tap to change which desktop this follows.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(linkColor(link))
                )
                Spacer(Modifier.width(5.dp))
                BasicText(
                    text = "desk · ${linkWord(link)} ›",
                    style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 10.sp)
                )
            }
        }
        Spacer(Modifier.weight(1f))
        BasicText(
            text = "new",
            style = DaexTheme.typography.mono.copy(
                color = if (link is DeskLink.Following) tones.soft else tones.faint,
                fontSize = 12.sp
            ),
            modifier = Modifier
                .clickable(enabled = link is DeskLink.Following, onClick = onNew)
                .padding(vertical = 6.dp, horizontal = 4.dp)
        )
    }
}

@Composable
private fun linkColor(link: DeskLink): Color = when (link) {
    is DeskLink.Following -> DaexTheme.colors.ramp[2]
    is DeskLink.Connecting, is DeskLink.Retrying -> DaexTheme.colors.tones.dim
    is DeskLink.Refused -> DaexTheme.colors.warning
    DeskLink.Off -> DaexTheme.colors.tones.faint
}

private fun linkWord(link: DeskLink): String = when (link) {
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
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.dim, fontSize = 11.sp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DeskConversationList(
    messages: List<Message>,
    /** Above the conversation: the open project and what the agent may do. */
    header: @Composable () -> Unit,
    speakingId: String?,
    onSpeak: (Message) -> Unit
) {
    val tones = DaexTheme.colors.tones
    val rows = remember(messages) {
        val grouped = mutableListOf<List<Message>>()
        for (m in messages) {
            val last = grouped.lastOrNull()
            if (m.role == "system" && last != null && last.first().role == "system") {
                grouped[grouped.lastIndex] = last + m
            } else {
                grouped += listOf(m)
            }
        }
        grouped
    }
    val listState = rememberLazyListState()
    LaunchedEffect(rows.size, messages.lastOrNull()?.content) {
        if (rows.isNotEmpty()) listState.animateScrollToItem(rows.lastIndex)
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item {
            header()
        }
        if (rows.isEmpty()) {
            item {
                BasicText(
                    text = "ask ICARUS anything",
                    style = DaexTheme.typography.body2.copy(color = tones.dim),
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
                    onSpeak = if (msg.role == "model") ({ onSpeak(msg) }) else null
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DeskInput(enabled: Boolean, isBusy: Boolean, onSend: (String) -> Unit, onStop: () -> Unit) {
    val tones = DaexTheme.colors.tones
    var text by rememberSaveable { mutableStateOf("") }
    val canSend = enabled && text.isNotBlank()
    val send = {
        if (canSend) {
            onSend(text)
            text = ""
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            enabled = enabled,
            textStyle = DaexTheme.typography.body1.copy(color = tones.white),
            cursorBrush = SolidColor(DaexTheme.colors.icarus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            maxLines = 5,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(22.dp))
                .background(DaexTheme.colors.surface)
                .border(1.dp, tones.faint, RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            decorationBox = { field ->
                if (text.isEmpty()) {
                    BasicText(
                        if (enabled) "ask ICARUS on the desktop" else "not connected",
                        style = DaexTheme.typography.body1.copy(color = tones.hint)
                    )
                }
                field()
            }
        )
        Spacer(Modifier.width(8.dp))
        // Send becomes stop while he works (the TUI's esc).
        val stopping = isBusy && text.isBlank()
        SendStopButton(stopping = stopping, active = stopping || canSend) { if (stopping) onStop() else send() }
    }
}

@Composable
private fun SendStopButton(stopping: Boolean, active: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (active) DaexTheme.colors.primary else DaexTheme.colors.surfaceVariant)
            .clickable(enabled = active, onClick = onClick)
    ) {
        BasicText(
            text = if (stopping) "■" else "↑",
            style = DaexTheme.typography.mono.copy(
                color = if (active) DaexTheme.colors.onPrimary else DaexTheme.colors.tones.faint,
                fontSize = 16.sp
            )
        )
    }
}
