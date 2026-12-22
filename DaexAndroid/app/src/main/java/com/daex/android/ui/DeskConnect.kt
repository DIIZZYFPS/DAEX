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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DiscoveredDesk
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.theme.DaexTheme

// The Desk screen before it follows a session: discovered desktops on Wi-Fi, saved desktops,
// manual MagicDNS entry, and what the Portal said.

/** No link yet (or switching desktops): discovered LAN Portals, saved desktops, and manual entry. */
@Suppress("FunctionNaming", "LongParameterList")
@Composable
internal fun DeskConnectPanel(
    link: DeskLink,
    address: String,
    savedAddresses: List<String> = emptyList(),
    discoveredDesks: List<DiscoveredDesk> = emptyList(),
    onConnect: (String) -> String?,
    onRemoveSaved: (String) -> Unit = {},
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
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BasicText("use a desktop as your model", style = DaexTheme.typography.body1.copy(color = tones.white))
        BasicText(
            "ICARUS keeps running on your desktop with its folder, tools and memory. " +
                "This phone asks and follows along over Tailscale.",
            style = DaexTheme.typography.body2.copy(color = tones.dim, lineHeight = 18.sp)
        )
        DiscoveredSection(discoveredDesks, address) { picked ->
            input = picked
            problem = onConnect(picked)
        }
        SavedDesktopsSection(
            savedAddresses = savedAddresses,
            currentAddress = address,
            onPick = { saved ->
                input = saved
                problem = onConnect(saved)
            },
            onRemove = onRemoveSaved
        )
        Spacer(Modifier.height(2.dp))
        BasicText("or enter address", style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp))
        AddressField(
            value = input,
            onChange = {
                input = it
                problem = null
            },
            onConnect = { problem = onConnect(input) }
        )
        ConnectStatus(link, problem)
        DeskConnectFooter(onCancel)
    }
}

@Suppress("FunctionNaming")
@Composable
private fun DeskConnectFooter(onCancel: (() -> Unit)?) {
    val tones = DaexTheme.colors.tones
    Spacer(Modifier.height(4.dp))
    BasicText(
        text = "on the desktop, open the TUI (or run python -m portal serve). Desktops on the same " +
            "Wi-Fi show up above automatically. The first time, connect and accept this phone on the " +
            "desktop: the TUI shows a card for it (or run python -m portal devices pending).",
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

@Suppress("FunctionNaming")
@Composable
private fun SavedDesktopsSection(
    savedAddresses: List<String>,
    currentAddress: String,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    if (savedAddresses.isEmpty()) return
    SectionLabel("saved desktops", Modifier.padding(top = 6.dp, bottom = 2.dp))
    Group {
        savedAddresses.forEach { saved ->
            val active = saved.equals(currentAddress, ignoreCase = true)
            ListRow(
                title = saved.substringBefore('.'),
                about = saved,
                modifier = Modifier.clickable(role = Role.Button) { onPick(saved) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LitDot(active)
                    WordButton("remove", color = DaexTheme.colors.error) { onRemove(saved) }
                }
            }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun DiscoveredSection(
    discovered: List<DiscoveredDesk>,
    currentAddress: String,
    onPick: (String) -> Unit
) {
    val tones = DaexTheme.colors.tones
    SectionLabel("on this network", Modifier.padding(top = 6.dp, bottom = 2.dp))
    if (discovered.isEmpty()) {
        BasicText(
            text = "looking for DAEX desktops on your Wi-Fi…",
            style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp)
        )
    } else {
        Group {
            discovered.forEach { desk ->
                val active = desk.address.equals(currentAddress, ignoreCase = true)
                ListRow(
                    title = desk.displayName,
                    about = desk.address,
                    modifier = Modifier.clickable(role = Role.Button) { onPick(desk.address) }
                ) {
                    if (active) {
                        LitDot(true)
                    } else {
                        BasicText(
                            text = "connect",
                            style = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 12.sp)
                        )
                    }
                }
            }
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
