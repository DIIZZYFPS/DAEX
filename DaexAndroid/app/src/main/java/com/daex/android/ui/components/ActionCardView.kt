package com.daex.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.ActionCard.Kind
import com.daex.android.framework.cards.ActionCard.State
import com.daex.android.ui.theme.DaexTheme

/**
 * One [ActionCard]. `onAnswer` gets the card with what the user picked and wrote, and whether they
 * said yes. Once answered, it only says what happened.
 */
@Suppress("FunctionNaming")
@Composable
fun ActionCardView(card: ActionCard, isFresh: Boolean, onAnswer: (card: ActionCard, accept: Boolean) -> Unit) {
    val tones = DaexTheme.colors.tones
    var choice by rememberSaveable(card.id) { mutableIntStateOf(card.choice) }
    var text by rememberSaveable(card.id) { mutableStateOf(card.text.orEmpty()) }
    val edited = card.copy(choice = choice, text = card.text?.let { text })
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .cardBackdrop()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CardHead(card, isFresh)
        if (card.canAct) {
            CardChoices(edited) { choice = it }
            if (card.text != null) {
                DaexTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(HAIRLINE_DP.dp, hairline(), RoundedCornerShape(8.dp)),
                    placeholder = "message",
                    textStyle = DaexTheme.typography.body1.copy(color = tones.white, fontSize = 15.sp),
                    backgroundColor = DaexTheme.colors.background.copy(alpha = FIELD_BACKDROP_ALPHA),
                    maxLines = MESSAGE_LINES
                )
            }
        } else if (card.text != null) {
            CardNote(card.text)
        }
        CardEnding(card)
        if (card.canAct) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WordButton("not now") { onAnswer(edited, false) }
                Spacer(Modifier.weight(1f))
                WordButton(
                    if (card.state == State.FAILED) "try again" else card.kind.verb,
                    strong = true,
                    enabled = edited.isComplete
                ) { onAnswer(edited, true) }
            }
        }
    }
}

/** What it is and what it is about, beside its picture. */
@Suppress("FunctionNaming")
@Composable
internal fun CardHead(card: ActionCard, isFresh: Boolean, hasFigure: Boolean = true) {
    val tones = DaexTheme.colors.tones
    val isOpen = card.canAct || card.state == State.SHOWN
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicText(card.kind.label, style = DaexTheme.typography.mono.copy(color = tones.tool, fontSize = 12.sp))
            BasicText(
                if (isOpen) card.title else card.about,
                style = DaexTheme.typography.body1.copy(
                    color = if (isOpen) tones.white else tones.soft,
                    fontSize = 18.sp,
                    lineHeight = 24.sp
                )
            )
            if (card.detail.isNotEmpty()) CardNote(card.detail)
        }
        if (hasFigure) CardFigure(card, isFresh)
    }
}

@Suppress("FunctionNaming")
@Composable
internal fun CardNote(text: String) =
    BasicText(text, style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.tones.soft, lineHeight = 19.sp))

/** Shared card surface: subtly translucent so the ambient aura and Icarus breathe softly behind it. */
@Composable
internal fun Modifier.cardBackdrop(): Modifier {
    val shape = RoundedCornerShape(16.dp)
    val sheen = Brush.verticalGradient(
        colors = listOf(DaexTheme.colors.onSurface.copy(alpha = CARD_SHEEN_ALPHA), Color.Transparent)
    )
    return this
        .clip(shape)
        .background(DaexTheme.colors.surface.copy(alpha = CARD_BACKDROP_ALPHA))
        .background(sheen)
        .border(HAIRLINE_DP.dp, hairline(), shape)
}

/** What became of it; nothing while it waits. */
@Suppress("FunctionNaming")
@Composable
private fun CardEnding(card: ActionCard) {
    val text = when (card.state) {
        State.WAITING, State.SHOWN -> return
        State.WORKING -> when (card.kind) {
            Kind.TEXT -> "sending"
            Kind.TIMER -> "starting"
            else -> "working"
        }
        State.DONE, State.FAILED -> card.outcome
        State.DISMISSED -> "not now"
        State.EXPIRED -> "expired · ask again if you still want it"
    }
    val color = if (card.state == State.FAILED) DaexTheme.colors.warning else DaexTheme.colors.tones.dim
    BasicText(text, style = DaexTheme.typography.mono.copy(color = color, fontSize = 12.sp, lineHeight = 17.sp))
}

@Suppress("FunctionNaming")
@Composable
private fun CardChoices(card: ActionCard, onPick: (Int) -> Unit) {
    when {
        card.choices.isEmpty() -> return
        card.kind == Kind.DIRECTIONS && card.choices.size > 1 ->
            Choices(
                options = card.choices.mapIndexed { i, way -> i to way.label },
                picked = card.choice,
                onPick = onPick,
                modifier = Modifier.fillMaxWidth(),
                fill = true
            )
        card.choices.size == 1 -> if (card.choices[0].label.isNotEmpty()) CardNote(card.choices[0].label)
        else -> Column {
            card.choices.forEachIndexed { i, option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(selected = i == card.choice, role = Role.RadioButton) { onPick(i) }
                        .heightIn(min = 44.dp)
                        .padding(vertical = 8.dp)
                ) {
                    if (i == card.choice) {
                        LitDot(on = true)
                    } else {
                        // LitDot draws nothing when off, and this has to look like it can be picked.
                        Box(
                            Modifier
                                .size(LIT_DOT_DP.dp)
                                .padding(RING_INSET_DP.dp)
                                .border(1.dp, DaexTheme.colors.tones.hint, CircleShape)
                        )
                    }
                    BasicText(
                        option.label,
                        style = DaexTheme.typography.body2.copy(
                            color = if (i == card.choice) DaexTheme.colors.tones.white else DaexTheme.colors.tones.soft
                        )
                    )
                }
            }
        }
    }
}

private const val MESSAGE_LINES = 8
private const val LIT_DOT_DP = 20
private const val RING_INSET_DP = 4
private const val CARD_BACKDROP_ALPHA = 0.84f
private const val CARD_SHEEN_ALPHA = 0.035f
private const val FIELD_BACKDROP_ALPHA = 0.52f
