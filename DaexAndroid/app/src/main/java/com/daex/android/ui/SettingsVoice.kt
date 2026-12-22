package com.daex.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.daex.android.ui.components.ConfirmDialog
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.SwitchRow
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.HapticType
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel

private data class Voice(val id: Int, val name: String, val about: String)

private val voices = listOf(
    Voice(id = 0, name = "Alloy", about = "woman, US"),
    Voice(id = 1, name = "Bella", about = "woman, US"),
    Voice(id = 2, name = "Nicole", about = "woman, US"),
    Voice(id = 3, name = "Sarah", about = "woman, US"),
    Voice(id = 4, name = "Sky", about = "woman, US"),
    Voice(id = 5, name = "Adam", about = "man, US"),
    Voice(id = 6, name = "Michael", about = "man, US"),
    Voice(id = 7, name = "Emma", about = "woman, UK"),
    Voice(id = 8, name = "Isabella", about = "woman, UK"),
    Voice(id = 9, name = "George", about = "man, UK"),
    Voice(id = 10, name = "Lewis", about = "man, UK")
)

internal fun voiceName(id: Int): String = voices.firstOrNull { it.id == id }?.name ?: "on"

@Composable
internal fun VoicePage(ttsViewModel: TtsViewModel, settingsViewModel: SettingsViewModel) {
    val on by ttsViewModel.isTtsEnabled.collectAsState()
    val isHere by ttsViewModel.isTtsDownloaded.collectAsState()
    val isDownloading by ttsViewModel.isTtsDownloading.collectAsState()
    val progress by ttsViewModel.ttsDownloadProgress.collectAsState()
    Spacer(Modifier.height(8.dp))
    Group { SwitchRow("read answers aloud", on, "with a voice that runs on this phone", ttsViewModel::setTtsEnabled) }
    AnimatedVisibility(visible = on) {
        Column {
            when {
                isHere -> VoiceChoices(ttsViewModel, settingsViewModel)
                isDownloading -> PageNote("downloading the voice, $progress%")
                else -> {
                    PageNote("The voice has to be downloaded once.")
                    WordButton("download the voice", Modifier.fillMaxWidth(), strong = true) {
                        ttsViewModel.downloadTtsModel()
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceChoices(ttsViewModel: TtsViewModel, settingsViewModel: SettingsViewModel) {
    val context = LocalContext.current
    val picked by ttsViewModel.ttsVoiceId.collectAsState()
    var deleting by remember { mutableStateOf(false) }
    SectionLabel("voice")
    Group {
        voices.forEach { voice ->
            ListRow(
                voice.name,
                Modifier.selectable(selected = voice.id == picked, role = Role.RadioButton) {
                    ttsViewModel.setTtsVoiceId(voice.id)
                    ttsViewModel.previewVoice(voice.id, "Hi, I'm ${voice.name}.")
                    settingsViewModel.triggerHapticFeedback(context, type = HapticType.TICK)
                },
                voice.about
            ) {
                LitDot(voice.id == picked)
            }
        }
    }
    WordButton("delete the voice", Modifier.padding(top = 16.dp), color = DaexTheme.colors.error) { deleting = true }
    ConfirmDialog(
        visible = deleting,
        title = "delete the voice?",
        message = "Answers are no longer read aloud. It can be downloaded again.",
        confirmLabel = "delete",
        onConfirm = ttsViewModel::deleteTtsModel,
        onDismiss = { deleting = false }
    )
}
