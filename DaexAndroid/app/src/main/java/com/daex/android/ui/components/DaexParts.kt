package com.daex.android.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.ui.theme.DaexTheme

// The pieces every page is built from, so they look and respond the same: a switch between a few
// choices, the chat screens' top bar, page headers and list rows.

/** Where the conversation happens: with this phone's engine, or with ICARUS on the desktop. */
enum class Place(val label: String) {
    PHONE("phone"), DESK("desk");

    val other: Place get() = if (this == PHONE) DESK else PHONE
}

@Composable
fun PlaceSwitch(place: Place, onPlace: (Place) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false) {
    Choices(Place.entries.map { it to it.label }, place, onPlace, modifier, fill)
}

/** The top of both chat screens: the sidebar, where you are, and a new chat there. */
@Composable
fun ChatTopBar(
    place: Place,
    onPlace: (Place) -> Unit,
    onMenu: () -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
    canStartNew: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphButton("☰", "open the sidebar", onMenu)
        PlaceMark(place) { onPlace(place.other) }
        GlyphButton("+", "new chat", onNew, enabled = canStartNew)
    }
}

/**
 * Which of the two chats this is. Two dots say there is another one beside it, a swipe away; a tap
 * goes there too, for whoever can't swipe.
 */
@Composable
private fun PlaceMark(place: Place, onOther: () -> Unit) {
    val colors = DaexTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClickLabel = "go to the ${place.other.label}", role = Role.Button, onClick = onOther)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp)
    ) {
        BasicText(
            place.label,
            style = DaexTheme.typography.mono.copy(color = colors.tones.body, fontSize = 13.sp, letterSpacing = 1.sp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Place.entries.forEach {
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (it == place) colors.primary else colors.tones.faint))
            }
        }
    }
}

/** A one-character button with a full-size touch target, named for screen readers. */
@Composable
fun GlyphButton(glyph: String, says: String, onClick: () -> Unit, enabled: Boolean = true) {
    val tones = DaexTheme.colors.tones
    val source = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .gives(source)
            .clip(CircleShape)
            .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = says }
    ) {
        BasicText(
            glyph,
            style = DaexTheme.typography.h2.copy(
                color = if (enabled) tones.white else tones.hint.copy(alpha = 0.55f)
            )
        )
    }
}

private const val TITLE_MS = 140

/** The top of a page that was opened from somewhere: the way back, and what it is. */
@Composable
fun PageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphButton("←", "back", onBack)
        AnimatedContent(
            targetState = title,
            transitionSpec = {
                fadeIn(tween(TITLE_MS, delayMillis = TITLE_MS / 2)) togetherWith
                    fadeOut(tween(TITLE_MS)) using SizeTransform(clip = false)
            },
            label = "title"
        ) {
            BasicText(
                text = it,
                modifier = Modifier.padding(start = 4.dp),
                style = DaexTheme.typography.h1.copy(color = DaexTheme.colors.tones.white, fontSize = 18.sp)
            )
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = DaexTheme.colors.tones.tool) {
    BasicText(
        text = text,
        modifier = modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
        style = DaexTheme.typography.mono.copy(color = color, fontSize = 12.sp)
    )
}

/** A title with a line about it, and room for something at the end. The caller makes it respond. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    about: String? = null,
    titleColor: Color = DaexTheme.colors.tones.white,
    end: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(title, style = DaexTheme.typography.body1.copy(color = titleColor))
            if (!about.isNullOrBlank()) {
                BasicText(
                    about,
                    style = DaexTheme.typography.body2.copy(
                        color = DaexTheme.colors.tones.tool,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                )
            }
        }
        end()
    }
}

/** Goes somewhere, with what is set there now. */
@Composable
fun LinkRow(title: String, about: String? = null, value: String? = null, onClick: () -> Unit) {
    val tones = DaexTheme.colors.tones
    ListRow(title, Modifier.clickable(role = Role.Button, onClick = onClick), about) {
        value?.let {
            BasicText(
                it,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp),
                style = DaexTheme.typography.mono.copy(color = tones.tool, fontSize = 13.sp)
            )
        }
        BasicText("›", style = DaexTheme.typography.body1.copy(color = tones.tool))
    }
}

/** Something that is on or off; the whole row switches it. */
@Composable
fun SwitchRow(title: String, checked: Boolean, about: String? = null, onChange: (Boolean) -> Unit) {
    val tick = LocalTick.current
    ListRow(
        title,
        Modifier.toggleable(value = checked, role = Role.Switch) {
            tick()
            onChange(it)
        },
        about
    ) { DaexSwitch(checked) }
}

/** A word that does something. `strong` for the one thing a row or card is for. */
@Composable
fun WordButton(
    text: String,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    enabled: Boolean = true,
    color: Color = DaexTheme.colors.tones.white,
    onClick: () -> Unit
) {
    val colors = DaexTheme.colors
    val source = remember { MutableInteractionSource() }
    val ink = when {
        !enabled -> colors.tones.hint
        strong -> colors.tones.white
        else -> color
    }
    val lit = strong && enabled
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .gives(source)
            .clip(CircleShape)
            .background(if (lit) colors.primary.copy(alpha = 0.16f) else colors.onSurface.copy(alpha = 0.04f))
            .border(HAIRLINE_DP.dp, if (lit) colors.primary else hairline(), CircleShape)
            .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        BasicText(text, style = DaexTheme.typography.mono.copy(color = ink, fontSize = 13.sp))
    }
}
