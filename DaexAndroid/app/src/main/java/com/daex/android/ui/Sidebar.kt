package com.daex.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.PlaceSwitch
import com.daex.android.ui.components.hairline
import com.daex.android.ui.components.pageTransition
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.DeskViewModel

/** What the sidebar can ask of the app around it. Each also closes the sidebar. */
data class SidebarActions(
    val onPlace: (Place) -> Unit,
    val onClose: () -> Unit,
    val onOpenSavedPrompts: () -> Unit,
    val onOpenEngines: () -> Unit,
    val onOpenSettings: () -> Unit
)

/**
 * One sidebar for both places. The switch at the top changes place and keeps it open, so the
 * other side's chats are one tap away: this phone's conversations, or the desktop's sessions.
 */
@Composable
fun Sidebar(place: Place, chatViewModel: ChatViewModel, deskViewModel: DeskViewModel, actions: SidebarActions) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(SIDEBAR_WIDTH_DP.dp)
            .background(DaexTheme.colors.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp)
    ) {
        PlaceSwitch(place, actions.onPlace, Modifier.fillMaxWidth().padding(vertical = 12.dp), fill = true)
        AnimatedContent(
            targetState = place,
            modifier = Modifier.weight(1f),
            transitionSpec = { pageTransition(deeper = targetState == Place.DESK) },
            label = "place"
        ) { shown ->
            Column {
                Box(modifier = Modifier.weight(1f)) {
                    when (shown) {
                        Place.PHONE -> PhoneChats(chatViewModel, actions.onClose)
                        Place.DESK -> DeskChats(deskViewModel, actions.onClose)
                    }
                }
                Box(Modifier.fillMaxWidth().height(HAIRLINE_DP.dp).background(hairline()))
                if (shown == Place.DESK) DeskAddressRow(deskViewModel, actions.onClose)
                Footer(shown, actions)
            }
        }
    }
}

@Composable
private fun Footer(place: Place, actions: SidebarActions) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (place == Place.PHONE) {
            FooterWord("prompts", actions.onOpenSavedPrompts)
            FooterWord("engines", actions.onOpenEngines)
        }
        FooterWord("settings", actions.onOpenSettings)
    }
}

@Composable
private fun FooterWord(text: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp)
    ) {
        BasicText(text, style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.tones.body, fontSize = 15.sp))
    }
}

/** The first row of either list: start another chat there. */
@Composable
internal fun NewChatRow(onClick: () -> Unit, enabled: Boolean = true) {
    val tones = DaexTheme.colors.tones
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp)
    ) {
        val color = if (enabled) tones.white else tones.hint
        BasicText("+", Modifier.width(24.dp), style = DaexTheme.typography.body1.copy(color = color))
        BasicText("new chat", style = DaexTheme.typography.body1.copy(color = color))
    }
}

@Composable
internal fun SearchField(value: String, hint: String, onChange: (String) -> Unit) {
    val tones = DaexTheme.colors.tones
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = DaexTheme.typography.body2.copy(color = tones.white, fontSize = 15.sp),
        cursorBrush = SolidColor(DaexTheme.colors.icarus),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        decorationBox = { field ->
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(DaexTheme.colors.onSurface.copy(alpha = 0.04f))
                    .border(HAIRLINE_DP.dp, hairline(), CircleShape)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp)
            ) {
                if (value.isEmpty()) {
                    BasicText(hint, style = DaexTheme.typography.body2.copy(color = tones.dim, fontSize = 15.sp))
                }
                field()
            }
        }
    )
}

@Composable
internal fun SidebarNote(text: String) {
    BasicText(
        text,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
        style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.tones.tool, lineHeight = 20.sp)
    )
}

/** The row of the chat you are in: the same tint and hairline as anything else that is picked. */
@Composable
internal fun Modifier.sidebarRow(here: Boolean): Modifier {
    val shape = RoundedCornerShape(14.dp)
    val lit by animateFloatAsState(if (here) 1f else 0f, label = "here")
    val color = DaexTheme.colors.primary
    return fillMaxWidth()
        .clip(shape)
        .background(color.copy(alpha = 0.1f * lit))
        .border(HAIRLINE_DP.dp, color.copy(alpha = 0.45f * lit), shape)
}

internal const val SIDEBAR_WIDTH_DP = 320
