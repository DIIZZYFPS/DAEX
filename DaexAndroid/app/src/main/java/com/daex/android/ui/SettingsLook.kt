package com.daex.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.SwitchRow
import com.daex.android.ui.components.gives
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.daex.android.ui.theme.TokenScheme
import com.daex.android.ui.viewmodels.SettingsViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookPage(settingsViewModel: SettingsViewModel) {
    val context = LocalContext.current
    val isDark by settingsViewModel.isDarkMode.collectAsState()
    val picked by settingsViewModel.colorScheme.collectAsState()
    val aura by settingsViewModel.isAuraEnabled.collectAsState()
    val haptics by settingsViewModel.isHapticEnabled.collectAsState()

    SectionLabel("colours")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(top = 4.dp, bottom = 20.dp)
    ) {
        DesignTokens.schemes.forEach { scheme ->
            SchemeSwatch(scheme, isDark, scheme.name == picked) { settingsViewModel.setColorScheme(scheme.name) }
        }
    }
    Group {
        SwitchRow("dark", isDark, onChange = settingsViewModel::setDarkMode)
        SwitchRow("ICARUS behind the chat", aura, "he moves with what he is doing", settingsViewModel::setAuraEnabled)
        SwitchRow("haptics", haptics, "a tap you can feel on the main buttons") {
            settingsViewModel.setHapticEnabled(it)
            if (it) settingsViewModel.triggerHapticFeedback(context, force = true)
        }
    }
}

/** A scheme's 4-tone ramp as it will look: reversed in light mode. From the TUI's tokens.json. */
@Composable
private fun SchemeSwatch(scheme: TokenScheme, isDark: Boolean, picked: Boolean, onPick: () -> Unit) {
    val tones = DaexTheme.colors.tones
    val shape = RoundedCornerShape(12.dp)
    val source = remember { MutableInteractionSource() }
    val tick = LocalTick.current
    val ring by animateColorAsState(if (picked) tones.white else Color.Transparent, label = "ring")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .gives(source)
            .selectable(picked, source, indication = null, role = Role.RadioButton) {
                tick()
                onPick()
            }
    ) {
        Row(
            modifier = Modifier
                .width(96.dp)
                .height(48.dp)
                .border(1.dp, ring, shape)
                .padding(4.dp)
                .clip(RoundedCornerShape(8.dp))
        ) {
            (if (isDark) scheme.ramp else scheme.ramp.reversed()).forEach {
                Box(Modifier.weight(1f).fillMaxHeight().background(it))
            }
        }
        BasicText(
            scheme.name,
            style = DaexTheme.typography.mono.copy(color = if (picked) tones.white else tones.tool, fontSize = 13.sp)
        )
    }
}
