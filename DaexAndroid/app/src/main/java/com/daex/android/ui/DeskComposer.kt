package com.daex.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.daex.android.framework.desk.DeskSession
import com.daex.android.framework.desk.DeskSessions
import com.daex.android.ui.components.DaexButton
import com.daex.android.ui.components.DaexLoader
import com.daex.android.ui.components.DaexMicIcon
import com.daex.android.ui.components.DaexSendIcon
import com.daex.android.ui.components.DaexStopIcon
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.VoiceState

private enum class DeskActionMode { SEND, STOP, MIC, TRANSCRIBING }

/** Where you write on the Desk: to whoever answers in this session, or into the team chat. */
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun DeskComposer(
    deskViewModel: DeskViewModel,
    enabled: Boolean,
    isBusy: Boolean,
    inTeam: Boolean,
    audioSessionViewModel: AudioSessionViewModel? = null
) {
    val context = LocalContext.current
    val sessions by deskViewModel.sessions.collectAsState()
    val project by deskViewModel.project.collectAsState()
    val standing by deskViewModel.standing.collectAsState()
    val notice by deskViewModel.teamNotice.collectAsState()
    val fallbackVoice = remember { mutableStateOf(VoiceState.IDLE) }
    val voiceState by (audioSessionViewModel?.voiceState?.collectAsState() ?: fallbackVoice)
    var chatDraft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var teamDraft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val draft = if (inTeam) teamDraft else chatDraft
    val change = { value: TextFieldValue -> if (inTeam) teamDraft = value else chatDraft = value }
    val sendText: (String) -> Unit = { raw ->
        val text = raw.trim()
        // A line that didn't leave stays here to be sent again.
        if (enabled && text.isNotEmpty()) {
            val left = if (inTeam) deskViewModel.say(text) else deskViewModel.send(text)
            if (left) change(TextFieldValue())
        }
    }
    val send = { sendText(draft.text) }
    val toggleVoice = {
        audioSessionViewModel?.toggleVoiceInput(
            onTextResult = { recognized -> sendText(recognized) },
            onPartialResult = { partial -> change(TextFieldValue(partial, TextRange(partial.length))) }
        )
        Unit
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) toggleVoice()
    }
    val isDictating = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
    val hint = when {
        !enabled -> "not connected"
        voiceState == VoiceState.LISTENING -> "listening… tap stop to send"
        voiceState == VoiceState.PROCESSING -> "transcribing…"
        inTeam -> "to Icarus, or @name to an agent"
        else -> "ask ${standing.agent ?: "ICARUS"}"
    }
    Column {
        if (inTeam) {
            notice?.let { TeamNotice(it) }
            val team = remember(sessions, project.root) { DeskSessions.team(sessions.orEmpty(), project.root) }
            NameChoices(team, draft.text) { change(TextFieldValue(it, TextRange(it.length))) }
        }
        Row(
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(DaexTheme.colors.surface.copy(alpha = 0.85f))
                .border(
                    width = if (isDictating) 1.dp else HAIRLINE_DP.dp,
                    color = if (isDictating) DaexTheme.colors.primary.copy(alpha = 0.65f) else hairline(),
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(4.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            ComposerField(draft, hint, enabled && !isDictating, change, send, Modifier.weight(1f))
            val stopping = !inTeam && isBusy && draft.text.isBlank()
            val mode = when {
                voiceState == VoiceState.PROCESSING -> DeskActionMode.TRANSCRIBING
                voiceState == VoiceState.LISTENING || stopping -> DeskActionMode.STOP
                draft.text.isBlank() && audioSessionViewModel != null -> DeskActionMode.MIC
                else -> DeskActionMode.SEND
            }
            val active = enabled && (mode != DeskActionMode.SEND || draft.text.isNotBlank())
            DeskActionButton(mode = mode, active = active) {
                when {
                    isDictating -> toggleVoice()
                    stopping -> deskViewModel.stop()
                    draft.text.isBlank() && audioSessionViewModel != null -> {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (granted) toggleVoice() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    else -> send()
                }
            }
        }
    }
}

@Composable
private fun TeamNotice(text: String) {
    BasicText(
        text,
        style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.warning, lineHeight = 19.sp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

/** While an `@name` is being typed: the agents it could be. */
@Composable
private fun NameChoices(team: List<DeskSession>, text: String, onPick: (String) -> Unit) {
    if (!text.startsWith("@") || ' ' in text) return
    val matching = team.filter { it.name.contains(text.drop(1), ignoreCase = true) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(matching, key = { it.id }) { agent ->
            WordButton("@${agent.name}") { onPick("@${agent.name} ") }
        }
    }
}

@Composable
private fun ComposerField(
    value: TextFieldValue,
    hint: String,
    enabled: Boolean,
    onChange: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tones = DaexTheme.colors.tones
    BasicTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        textStyle = DaexTheme.typography.body1.copy(color = tones.white),
        cursorBrush = SolidColor(DaexTheme.colors.icarus),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        maxLines = 5,
        modifier = modifier.padding(horizontal = 18.dp, vertical = 14.dp),
        decorationBox = { field ->
            if (value.text.isEmpty()) {
                BasicText(hint, maxLines = 1, style = DaexTheme.typography.body1.copy(color = tones.dim))
            }
            field()
        }
    )
}

private const val IDLE_TINT = 0.12f

/** The same round button as in the phone's chat, morphing between mic, send, stop and transcribing. */
@Suppress("FunctionNaming")
@Composable
private fun DeskActionButton(mode: DeskActionMode, active: Boolean, onClick: () -> Unit) {
    val colors = DaexTheme.colors
    val idle = lerp(colors.surface, colors.onSurface, IDLE_TINT)
    val back by animateColorAsState(if (active) colors.primary else idle, label = "desk_action")
    val tick = LocalTick.current
    DaexButton(
        onClick = {
            tick()
            onClick()
        },
        enabled = active,
        modifier = Modifier.size(48.dp).semantics {
            contentDescription = when (mode) {
                DeskActionMode.STOP -> "stop"
                DeskActionMode.MIC -> "voice input"
                DeskActionMode.TRANSCRIBING -> "transcribing"
                DeskActionMode.SEND -> "send"
            }
            role = Role.Button
        },
        backgroundColor = back,
        useDefaultPadding = false,
        shape = CircleShape
    ) {
        val ink = if (active) colors.onPrimary else colors.tones.dim
        Crossfade(mode, label = "desk_action_icon") { current ->
            when (current) {
                DeskActionMode.STOP -> DaexStopIcon(ink, Modifier.size(20.dp))
                DeskActionMode.MIC -> DaexMicIcon(ink, Modifier.size(19.dp))
                DeskActionMode.TRANSCRIBING -> DaexLoader(size = 22.dp)
                DeskActionMode.SEND -> DaexSendIcon(ink, Modifier.size(22.dp))
            }
        }
    }
}
