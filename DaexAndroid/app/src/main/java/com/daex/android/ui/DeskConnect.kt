package com.daex.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskLink
import com.daex.android.ui.theme.DaexTheme

// The Desk screen before it follows a session: where the desktop is, and what the Portal said.

/** No link yet: where the desktop is, and what the Portal said if it refused. */
@Composable
internal fun DeskConnectPanel(
    link: DeskLink,
    address: String,
    onConnect: (String) -> String?,
    /** Set when opened over a conversation: go back to it unchanged. */
    onCancel: (() -> Unit)? = null
) {
    val tones = DaexTheme.colors.tones
    var input by rememberSaveable(address) { mutableStateOf(address) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BasicText(
            text = "use the desktop as your model",
            style = DaexTheme.typography.body1.copy(color = tones.white)
        )
        BasicText(
            text = "ICARUS keeps running on the desktop with its folder, tools and memory. " +
                "This phone asks and follows along over Tailscale.",
            style = DaexTheme.typography.body2.copy(color = tones.dim, lineHeight = 18.sp)
        )
        Spacer(Modifier.height(4.dp))
        BasicText("desktop", style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp))
        AddressField(
            value = input,
            onChange = {
                input = it
                problem = null
            },
            onConnect = { problem = onConnect(input) }
        )
        ConnectStatus(link, problem)
        Spacer(Modifier.height(8.dp))
        BasicText(
            text = "on the desktop, open the TUI (or run python -m portal serve). The first time, " +
                "connect and accept this phone on the desktop: the TUI shows a card for it " +
                "(or run python -m portal devices pending). The phone needs the Tailscale app on " +
                "the same tailnet.",
            style = DaexTheme.typography.body2.copy(color = tones.hint, fontSize = 12.sp, lineHeight = 17.sp)
        )
        onCancel?.let {
            BasicText(
                text = "cancel",
                style = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 13.sp),
                modifier = Modifier
                    .clickable(onClick = it)
                    .padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun AddressField(value: String, onChange: (String) -> Unit, onConnect: () -> Unit) {
    val tones = DaexTheme.colors.tones
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 14.sp),
            cursorBrush = SolidColor(DaexTheme.colors.icarus),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onConnect() }),
            modifier = Modifier
                .weight(1f)
                .border(1.dp, tones.faint, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { field ->
                if (value.isEmpty()) {
                    BasicText(
                        "name.tailnet.ts.net",
                        style = DaexTheme.typography.mono.copy(color = tones.faint, fontSize = 14.sp)
                    )
                }
                field()
            }
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = "connect",
            style = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 13.sp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(DaexTheme.colors.surfaceVariant)
                .clickable(onClick = onConnect)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

/** What the Portal said, selectable so the pairing command can be copied. */
@Composable
private fun ConnectStatus(link: DeskLink, problem: String?) {
    val status = when {
        problem != null -> problem
        link is DeskLink.Refused -> link.message
        link is DeskLink.Retrying -> "can't reach it yet (${link.reason})"
        link is DeskLink.Connecting -> "connecting to ${link.address.host}"
        else -> return
    }
    val warn = link is DeskLink.Refused || problem != null
    SelectionContainer {
        BasicText(
            status,
            style = DaexTheme.typography.mono.copy(
                color = if (warn) DaexTheme.colors.warning else DaexTheme.colors.tones.dim,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        )
    }
}
