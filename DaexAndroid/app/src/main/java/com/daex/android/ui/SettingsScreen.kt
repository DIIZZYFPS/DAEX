package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.daex.android.framework.tools.ToolRegistry
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LinkRow
import com.daex.android.ui.components.PageHeader
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.pageTransition
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel

/** The pages of the settings. The first lists the others, each with what is set there now. */
private enum class SettingsPage(val title: String) {
    ALL("settings"),
    ANSWERS("answers"),
    INSTRUCTIONS("your instructions"),
    MEMORY("memory"),
    TOOLS("tools"),
    VOICE("voice"),
    LOOK("look and feel"),
    ASSISTANT("assistant & background"),
    DOCUMENTS("documents"),
    PHONE("this phone")
}

@Suppress("FunctionNaming", "LongParameterList")
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    ttsViewModel: TtsViewModel,
    chatViewModel: ChatViewModel,
    deskViewModel: DeskViewModel,
    onBack: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenDesk: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onPreviewAssistant: () -> Unit = {}
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.ALL) }
    val back = { if (page == SettingsPage.ALL) onBack() else page = SettingsPage.ALL }
    val listScroll = rememberScrollState() // kept while one of the pages is open
    BackHandler(onBack = back)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        PageHeader(page.title, back)
        AnimatedContent(
            targetState = page,
            modifier = Modifier.weight(1f),
            transitionSpec = { pageTransition(deeper = initialState == SettingsPage.ALL) },
            label = "settings"
        ) { shown ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(if (shown == SettingsPage.ALL) listScroll else rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                when (shown) {
                    SettingsPage.ALL -> {
                        IcarusLinks(settingsViewModel, ttsViewModel, chatViewModel) { page = it }
                        PlaceLinks(settingsViewModel, deskViewModel, onOpenGallery, onOpenDesk)
                        AppLinks(settingsViewModel, chatViewModel, deskViewModel) { page = it }
                        HelpLinks(onReplayOnboarding)
                    }
                    SettingsPage.ANSWERS -> AnswersPage(settingsViewModel)
                    SettingsPage.INSTRUCTIONS -> InstructionsPage(settingsViewModel)
                    SettingsPage.MEMORY -> MemoryPage(chatViewModel)
                    SettingsPage.TOOLS -> ToolsPage(settingsViewModel)
                    SettingsPage.VOICE -> VoicePage(ttsViewModel, settingsViewModel)
                    SettingsPage.LOOK -> LookPage(settingsViewModel)
                    SettingsPage.ASSISTANT -> AssistantPage(settingsViewModel, deskViewModel, onPreviewAssistant)
                    SettingsPage.DOCUMENTS -> DocumentsPage(chatViewModel)
                    SettingsPage.PHONE -> PhonePage(settingsViewModel)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun IcarusLinks(
    settingsViewModel: SettingsViewModel,
    ttsViewModel: TtsViewModel,
    chatViewModel: ChatViewModel,
    onOpen: (SettingsPage) -> Unit
) {
    val instructions by settingsViewModel.customSystemPrompt.collectAsState()
    val toolsOn by settingsViewModel.isToolCallingEnabled.collectAsState()
    val disabled by settingsViewModel.disabledToolIds.collectAsState()
    val speaks by ttsViewModel.isTtsEnabled.collectAsState()
    val voice by ttsViewModel.ttsVoiceId.collectAsState()
    val temperature by settingsViewModel.inferenceTemperature.collectAsState()

    SectionLabel("ICARUS on this phone")
    Group {
        LinkRow("your instructions", value = if (instructions.isBlank()) "none" else instructions) {
            onOpen(SettingsPage.INSTRUCTIONS)
        }
        LinkRow("memory", "what he remembers about you") {
            chatViewModel.loadCoreMemory()
            onOpen(SettingsPage.MEMORY)
        }
        val tools = ToolRegistry.ALL.count { it.name !in disabled }
        LinkRow("tools", value = if (toolsOn) "$tools on" else "off") { onOpen(SettingsPage.TOOLS) }
        LinkRow("voice", value = if (speaks) voiceName(voice) else "off") { onOpen(SettingsPage.VOICE) }
        LinkRow("answers", value = warmth(temperature)) { onOpen(SettingsPage.ANSWERS) }
    }
}

@Composable
private fun PlaceLinks(
    settingsViewModel: SettingsViewModel,
    deskViewModel: DeskViewModel,
    onOpenGallery: () -> Unit,
    onOpenDesk: () -> Unit
) {
    val engine by settingsViewModel.currentModel.collectAsState()
    val address by deskViewModel.address.collectAsState()
    SectionLabel("where he runs")
    Group {
        LinkRow("engines", value = engine?.shortName ?: "none", onClick = onOpenGallery)
        LinkRow("desktop", value = address.substringBefore('.').ifBlank { "not set up" }, onClick = onOpenDesk)
    }
}

@Suppress("FunctionNaming")
@Composable
private fun AppLinks(
    settingsViewModel: SettingsViewModel,
    chatViewModel: ChatViewModel,
    deskViewModel: DeskViewModel,
    onOpen: (SettingsPage) -> Unit
) {
    val scheme by settingsViewModel.colorScheme.collectAsState()
    val dark by settingsViewModel.isDarkMode.collectAsState()
    val documents by chatViewModel.uploadedFiles.collectAsState()
    val bgWatch by deskViewModel.backgroundWatchEnabled.collectAsState()
    SectionLabel("app")
    Group {
        LinkRow("look and feel", value = "$scheme, ${if (dark) "dark" else "light"}") { onOpen(SettingsPage.LOOK) }
        LinkRow(
            "assistant & background",
            about = "side-key overlay, Desk notifications, idle memory",
            value = if (bgWatch) "watching" else null
        ) {
            onOpen(SettingsPage.ASSISTANT)
        }
        LinkRow("documents", value = if (documents.isEmpty()) "none" else "${documents.size}") {
            onOpen(SettingsPage.DOCUMENTS)
        }
        LinkRow("this phone", value = settingsViewModel.deviceSpecs?.model) { onOpen(SettingsPage.PHONE) }
        ClearHistoryRow(chatViewModel)
    }
}
