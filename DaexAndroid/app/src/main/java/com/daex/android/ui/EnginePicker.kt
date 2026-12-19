package com.daex.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.domain.Model
import com.daex.android.domain.ModelBank
import com.daex.android.framework.BackendType
import com.daex.android.ui.components.Choices
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LinkRow
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.SettingsViewModel

/** Under the chat's top bar: the engine that answers and what it's doing. Tap to change it. */
@Composable
internal fun EngineLine(model: Model?, status: String, color: Color, canSwitch: Boolean, onClick: () -> Unit) {
    val tones = DaexTheme.colors.tones
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canSwitch, role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp)
    ) {
        if (model != null) Box(Modifier.padding(end = 8.dp).size(6.dp).clip(CircleShape).background(color))
        BasicText(
            text = (model?.let { "${it.shortName} · $status" } ?: "choose an engine") + if (canSwitch) "  ▾" else "",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = DaexTheme.typography.mono.copy(color = tones.tool, fontSize = 12.sp)
        )
    }
}

/**
 * Which engine answers in this phone's chat: one that's downloaded, or the desktop's model run
 * with this phone's tools. Talking to ICARUS on the desktop is a place, not an engine, so that is
 * the switch at the top of the chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnginePicker(
    visible: Boolean,
    settingsViewModel: SettingsViewModel,
    onPicked: (Model) -> Unit,
    onOpenEngines: () -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return
    val downloaded by settingsViewModel.downloadedModelIds.collectAsState()
    val current by settingsViewModel.currentModel.collectAsState()
    val pick = { model: Model ->
        onPicked(model)
        settingsViewModel.loadModel(model)
        onClose()
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DaexTheme.colors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = DaexTheme.colors.tones.faint) }
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            SectionLabel("on this phone", Modifier.padding(top = 0.dp))
            val here = ModelBank.generativeModels.filter { it.id in downloaded }
            Group {
                here.forEach { model ->
                    val inUse = model.id == current?.id
                    EngineChoice(model, inUse, "${sizeText(model.size)} · ${runsOn(model)}") { pick(model) }
                    if (inUse) BackendChoice(model, settingsViewModel)
                }
                if (here.isEmpty()) ListRow("none yet", about = "download one to chat without a connection")
                LinkRow(if (here.isEmpty()) "get an engine" else "more engines", onClick = onOpenEngines)
            }
            SectionLabel("on your desktop")
            Group {
                EngineChoice(
                    ModelBank.deskModel,
                    current?.isRemote == true,
                    "the desktop's model, with this phone's chats, tools and memory"
                ) { pick(ModelBank.deskModel) }
            }
        }
    }
}

@Composable
private fun EngineChoice(model: Model, picked: Boolean, about: String, onPick: () -> Unit) {
    ListRow(
        title = model.shortName,
        about = about,
        modifier = Modifier.selectable(selected = picked, role = Role.RadioButton, onClick = onPick)
    ) {
        LitDot(picked)
    }
}

/** What the engine runs on, for one that can run on more than one thing. */
@Composable
private fun BackendChoice(model: Model, settingsViewModel: SettingsViewModel) {
    if (model.supportedBackends.size < 2) return
    val backend by settingsViewModel.selectedBackend.collectAsState()
    Choices(
        options = model.supportedBackends.map { it to it.name },
        picked = backend,
        onPick = {
            settingsViewModel.setBackend(it)
            // One that failed to load isn't reloaded by that: try it again on the other.
            val status = settingsViewModel.modelStatus.value
            if (status != ModelStatus.LOADING && status != ModelStatus.READY) settingsViewModel.loadModel(model)
        },
        modifier = Modifier.padding(start = 16.dp, bottom = 12.dp)
    )
}

/** "CPU or GPU", "the NPU (S26)". */
internal fun runsOn(model: Model): String =
    if (model.supportedBackends == listOf(BackendType.NPU)) {
        "NPU"
    } else {
        model.supportedBackends.joinToString(" or ") { it.name }
    }

private const val GB = 1_000_000_000.0

internal fun sizeText(bytes: Long): String = String.format(java.util.Locale.US, "%.1f GB", bytes / GB)
