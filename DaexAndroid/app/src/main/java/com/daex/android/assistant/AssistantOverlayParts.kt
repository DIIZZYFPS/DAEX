@file:Suppress("MagicNumber")

package com.daex.android.assistant

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard
import com.daex.android.ui.components.DaexButton
import com.daex.android.ui.components.DaexLoader
import com.daex.android.ui.components.DaexLogo
import com.daex.android.ui.components.DaexMicIcon
import com.daex.android.ui.components.DaexSendIcon
import com.daex.android.ui.components.DaexStopIcon
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.MessageLine
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.VoiceState

private const val MONITOR_COLS = 14
private const val SURFACE_SHEEN_ALPHA = 0.035f

/**
 * Quiet floating row above the voice monitor showing optional screen context attachment and
 * phone/desk switcher (only when Desk is paired).
 */
@Suppress("FunctionNaming", "LongParameterList")
@Composable
internal fun ContextAndPlaceRow(
    screenContext: AssistScreenContext?,
    screenAttached: Boolean,
    onToggleScreen: () -> Unit,
    target: Place,
    hasDesk: Boolean,
    onTarget: (Place) -> Unit
) {
    if (screenContext == null && !hasDesk) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (screenContext != null) {
            ScreenContextChip(
                context = screenContext,
                attached = screenAttached,
                onToggle = onToggleScreen,
                modifier = Modifier.weight(1f, fill = false)
            )
        } else {
            Spacer(Modifier.width(1.dp))
        }
        if (hasDesk) {
            Spacer(Modifier.width(8.dp))
            SleekPlacePill(target = target, onTarget = onTarget)
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun ScreenContextChip(
    context: AssistScreenContext,
    attached: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = DaexTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.86f))
            .border(
                width = HAIRLINE_DP.dp,
                color = if (attached) colors.primary.copy(alpha = 0.45f) else hairline(),
                shape = shape
            )
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (attached) colors.primary else colors.tones.hint)
        )
        context.screenshot?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 12.dp, height = 16.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
        BasicText(
            text = if (attached) "screen · ${context.shortSource}" else "screen muted",
            style = DaexTheme.typography.mono.copy(
                color = if (attached) colors.tones.soft else colors.tones.dim,
                fontSize = 11.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Suppress("FunctionNaming")
@Composable
private fun SleekPlacePill(target: Place, onTarget: (Place) -> Unit) {
    val colors = DaexTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.86f))
            .border(HAIRLINE_DP.dp, hairline(), shape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Place.entries.forEach { place ->
            val picked = place == target
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (picked) colors.primary.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable(role = Role.Button) { onTarget(place) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                BasicText(
                    text = place.label,
                    style = DaexTheme.typography.mono.copy(
                        color = if (picked) colors.primary else colors.tones.dim,
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

/**
 * Expanding floating DAEX card that opens above the voice monitor whenever Icarus is working,
 * replies, or emits an interactive tool card (Uber, timer, directions, weather, etc.).
 */
@Suppress("FunctionNaming", "LongParameterList", "LongMethod")
@Composable
internal fun ExpandedAssistantCard(
    messages: List<Message>,
    isPhone: Boolean,
    isBusy: Boolean,
    statusLabel: String,
    tokenSpeed: Double,
    queuedPromptText: String? = null,
    errorText: String? = null,
    onAnswerCard: (Message, ActionCard, Boolean) -> Unit,
    onChooseCard: (Message, ActionCard) -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = DaexTheme.colors
    val tones = colors.tones
    val shape = RoundedCornerShape(22.dp)
    val sheen = Brush.verticalGradient(
        colors = listOf(colors.onSurface.copy(alpha = SURFACE_SHEEN_ALPHA), Color.Transparent)
    )
    val listState = rememberLazyListState()
    val lastContent = messages.lastOrNull()?.content.orEmpty()
    val lastCards = messages.lastOrNull()?.cards?.size ?: 0
    val lastModelId = messages.lastOrNull { it.role == "model" }?.id

    LaunchedEffect(messages.size, lastContent.length, lastCards) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.98f))
            .background(sheen)
            .border(HAIRLINE_DP.dp, hairline(), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isBusy) {
                    DaexLoader(size = 16.dp)
                } else {
                    DaexLogo(size = 16.dp, ambient = true)
                }
                BasicText(
                    text = "ICARUS",
                    style = DaexTheme.typography.mono.copy(color = colors.icarus, fontSize = 12.sp)
                )
                if (statusLabel.isNotBlank()) {
                    BasicText(
                        text = "· $statusLabel",
                        style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BasicText(
                    text = "open ↗",
                    style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onOpenApp)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                BasicText(
                    text = "×",
                    style = DaexTheme.typography.body1.copy(color = tones.dim, fontSize = 16.sp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        if (messages.isNotEmpty()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    MessageLine(
                        message = msg,
                        isLastModel = msg.id == lastModelId,
                        isGenerating = isBusy,
                        tokenSpeed = tokenSpeed,
                        onCard = if (isPhone) { card, accept -> onAnswerCard(msg, card, accept) } else null,
                        onChoose = if (isPhone) { card -> onChooseCard(msg, card) } else null
                    )
                }
            }
        } else if (queuedPromptText != null) {
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BasicText(
                    text = queuedPromptText,
                    style = DaexTheme.typography.body1.copy(color = tones.soft, fontSize = 14.sp)
                )
                BasicText(
                    text = statusLabel.ifBlank { "warming engine…" },
                    style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp)
                )
            }
        } else if (!errorText.isNullOrBlank()) {
            BasicText(
                text = errorText,
                style = DaexTheme.typography.mono.copy(color = colors.burn, fontSize = 12.sp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
            )
        } else {
            BasicText(
                text = statusLabel.ifBlank { "warming engine…" },
                style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
            )
        }
    }
}

/**
 * Simple, sleek floating voice monitor pill matching DAEX's ExecutionScreen composer aesthetic:
 * translucent rounded capsule, subtle animated wave glow + fine Braille speech monitor while
 * listening, instant tap-to-type field, and circular primary mic/send/stop trigger.
 */
@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun SleekVoiceMonitorPill(
    text: String,
    onTextChange: (String) -> Unit,
    voiceState: VoiceState,
    amplitude: Float,
    isBusy: Boolean,
    isWarming: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onToggleVoice: () -> Unit
) {
    val colors = DaexTheme.colors
    val listening = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
    val shape = RoundedCornerShape(28.dp)

    val voiceProgress by animateFloatAsState(
        targetValue = if (listening) 1f else 0f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "pill_voice_progress"
    )
    val smoothAmp by animateFloatAsState(
        targetValue = if (voiceState == VoiceState.PROCESSING) 0.35f else amplitude,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "pill_amp"
    )
    var waveTime by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(listening, voiceProgress > 0f) {
        if (!listening && voiceProgress <= 0f) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    waveTime += dt
                }
                lastNs = now
            }
        }
    }
    val phase = waveTime * 3.2f
    val borderColor by animateColorAsState(
        targetValue = when {
            listening -> colors.primary.copy(alpha = 0.60f)
            isBusy -> colors.icarus.copy(alpha = 0.50f)
            else -> hairline()
        },
        animationSpec = tween(320),
        label = "pill_border"
    )
    val sheen = Brush.verticalGradient(
        colors = listOf(colors.onSurface.copy(alpha = SURFACE_SHEEN_ALPHA), Color.Transparent)
    )
    val horizon = Brush.horizontalGradient(
        colors = listOf(
            Color.Transparent,
            colors.primary.copy(alpha = 0.72f),
            colors.ramp.getOrElse(3) { colors.icarus }.copy(alpha = 0.85f),
            colors.primary.copy(alpha = 0.72f),
            Color.Transparent
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp, max = 160.dp)
            .shadow(18.dp, shape, ambientColor = colors.primary.copy(alpha = 0.24f))
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.97f))
            .background(sheen)
            .drawBehind {
                if (voiceProgress > 0f) {
                    drawSleekVoiceGlow(
                        phase = phase,
                        amplitude = smoothAmp,
                        color = colors.primary,
                        alpha = voiceProgress
                    )
                }
            }
            .border(width = if (listening || isBusy) 1.dp else HAIRLINE_DP.dp, color = borderColor, shape = shape)
    ) {
        if (listening || isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(horizon)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                if (isBusy || isWarming || voiceState == VoiceState.PROCESSING) {
                    DaexLoader(size = 20.dp)
                } else {
                    DaexLogo(size = 20.dp, ambient = true)
                }
            }
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                textStyle = DaexTheme.typography.body1.copy(color = colors.tones.white, fontSize = 15.sp),
                cursorBrush = SolidColor(colors.icarus),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend && text.isNotBlank()) onSend() }),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                decorationBox = { innerField ->
                    if (text.isEmpty()) {
                        VoiceMonitorPlaceholder(
                            voiceState = voiceState,
                            isWarming = isWarming,
                            amplitude = smoothAmp,
                            phase = phase
                        )
                    }
                    innerField()
                }
            )
            Spacer(Modifier.width(8.dp))
            SleekTriggerButton(
                isBusy = isBusy,
                voiceState = voiceState,
                hasText = text.isNotBlank(),
                canSend = canSend,
                onSend = onSend,
                onStop = onStop,
                onToggleVoice = onToggleVoice
            )
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun VoiceMonitorPlaceholder(
    voiceState: VoiceState,
    isWarming: Boolean,
    amplitude: Float,
    phase: Float
) {
    val colors = DaexTheme.colors
    when {
        voiceState == VoiceState.LISTENING -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BasicText(
                text = "listening",
                style = DaexTheme.typography.mono.copy(color = colors.tones.soft, fontSize = 12.sp)
            )
            BasicText(
                text = sleekBrailleMonitor(MONITOR_COLS, amplitude, phase),
                style = DaexTheme.typography.mono.copy(
                    color = colors.primary.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    letterSpacing = 0.8.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
        voiceState == VoiceState.PROCESSING -> BasicText(
            text = "transcribing…",
            style = DaexTheme.typography.mono.copy(color = colors.tones.soft, fontSize = 12.sp)
        )
        isWarming -> BasicText(
            text = "warming engine…",
            style = DaexTheme.typography.mono.copy(color = colors.tones.dim, fontSize = 12.sp)
        )
        else -> BasicText(
            text = "ask ICARUS",
            style = DaexTheme.typography.body1.copy(color = colors.tones.dim, fontSize = 15.sp)
        )
    }
}

@Suppress("FunctionNaming", "LongParameterList")
@Composable
private fun SleekTriggerButton(
    isBusy: Boolean,
    voiceState: VoiceState,
    hasText: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onToggleVoice: () -> Unit
) {
    val colors = DaexTheme.colors
    val listening = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
    val onClick: () -> Unit = when {
        isBusy -> onStop
        listening -> onToggleVoice
        hasText && canSend -> onSend
        else -> onToggleVoice
    }
    DaexButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        backgroundColor = colors.primary,
        useDefaultPadding = false,
        shape = CircleShape
    ) {
        when {
            isBusy || voiceState == VoiceState.LISTENING ->
                DaexStopIcon(color = colors.onPrimary, modifier = Modifier.size(16.dp))
            voiceState == VoiceState.PROCESSING ->
                DaexLoader(size = 22.dp)
            else -> Crossfade(targetState = !hasText, label = "assist_trigger_icon") { showMic ->
                if (showMic) {
                    DaexMicIcon(color = colors.onPrimary, modifier = Modifier.size(18.dp))
                } else {
                    DaexSendIcon(color = colors.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
