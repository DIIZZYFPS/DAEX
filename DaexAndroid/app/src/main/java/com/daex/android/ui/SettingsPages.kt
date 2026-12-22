package com.daex.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.BackendType
import com.daex.android.framework.tools.ToolRegistry
import com.daex.android.ui.components.ConfirmDialog
import com.daex.android.ui.components.DaexSlider
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LinkRow
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.SwitchRow
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import java.util.Locale

// The settings' pages that are plain rows. SettingsLook.kt and SettingsVoice.kt have the others.

private const val STRICT = 0.4f
private const val CREATIVE = 1.1f
private val ANSWER_TOKENS = 128f..4096f
private val TOP_K = 1f..100f

/** The temperature in a word. */
internal fun warmth(temperature: Float): String = when {
    temperature < STRICT -> "precise"
    temperature <= CREATIVE -> "balanced"
    else -> "creative"
}

private fun decimals(value: Float) = String.format(Locale.US, "%.2f", value)

@Composable
internal fun AnswersPage(settingsViewModel: SettingsViewModel) {
    val temperature by settingsViewModel.inferenceTemperature.collectAsState()
    val topK by settingsViewModel.inferenceTopK.collectAsState()
    val topP by settingsViewModel.inferenceTopP.collectAsState()
    val maxTokens by settingsViewModel.maxTokens.collectAsState()
    val drafts by settingsViewModel.isSpeculativeDecodingEnabled.collectAsState()
    val currentModel by settingsViewModel.currentModel.collectAsState()
    val supportsDrafts = currentModel?.supportedBackends != listOf(BackendType.NPU)

    Spacer(Modifier.height(8.dp))
    Group {
        SliderRow(
            "temperature",
            "${warmth(temperature)} · ${decimals(temperature)}",
            "lower sticks to the likely answer, higher is more varied",
            temperature,
            0f..2f,
            settingsViewModel::setInferenceTemperature
        )
        SliderRow(
            "longest answer",
            "$maxTokens tokens",
            "where an answer is cut off",
            maxTokens.toFloat(),
            ANSWER_TOKENS
        ) { settingsViewModel.setMaxTokens(it.toInt()) }
    }
    SectionLabel("fine tuning")
    Group {
        SliderRow(
            "top-k",
            "$topK",
            "how many words he picks the next one from",
            topK.toFloat(),
            TOP_K
        ) { settingsViewModel.setInferenceTopK(it.toInt()) }
        SliderRow(
            "top-p",
            decimals(topP),
            "how much of the likelihood those words cover",
            topP,
            0f..1f,
            settingsViewModel::setInferenceTopP
        )
        if (supportsDrafts) {
            SwitchRow(
                "draft ahead",
                drafts,
                "a small model guesses ahead to speed up answers (experimental, CPU/GPU)",
                settingsViewModel::setSpeculativeDecodingEnabled
            )
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: String,
    about: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val colors = DaexTheme.colors
    val tick = LocalTick.current
    var felt by remember { mutableStateOf(decimals(position)) }
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp)) {
        ListRow(title, about = about) {
            BasicText(value, style = DaexTheme.typography.mono.copy(color = colors.tones.white, fontSize = 13.sp))
        }
        DaexSlider(
            value = position,
            range = range,
            onChange = {
                val step = decimals(it)
                if (step != felt) {
                    felt = step
                    tick()
                }
                onChange(it)
            },
            says = Modifier.padding(horizontal = 16.dp).semantics { contentDescription = title }
        )
    }
}

@Composable
internal fun InstructionsPage(settingsViewModel: SettingsViewModel) {
    val instructions by settingsViewModel.customSystemPrompt.collectAsState()
    val tones = DaexTheme.colors.tones
    PageNote("Added to ICARUS's personality, in every chat on this phone. They don't replace it.")
    Group {
        BasicTextField(
            value = instructions,
            onValueChange = settingsViewModel::setCustomSystemPrompt,
            textStyle = DaexTheme.typography.body1.copy(color = tones.white, lineHeight = 24.sp),
            cursorBrush = SolidColor(DaexTheme.colors.icarus),
            modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp).padding(16.dp),
            decorationBox = { field ->
                if (instructions.isEmpty()) {
                    BasicText(
                        "for example: always answer in bullet points",
                        style = DaexTheme.typography.body1.copy(color = tones.dim)
                    )
                }
                field()
            }
        )
    }
}

@Composable
internal fun ToolsPage(settingsViewModel: SettingsViewModel) {
    val on by settingsViewModel.isToolCallingEnabled.collectAsState()
    val disabled by settingsViewModel.disabledToolIds.collectAsState()
    Spacer(Modifier.height(8.dp))
    Group {
        SwitchRow(
            "use tools",
            on,
            "let ICARUS look things up on this phone and act in it",
            settingsViewModel::setToolCallingEnabled
        )
    }
    AnimatedVisibility(visible = on) {
        Column {
            SectionLabel("which ones")
            Group {
                ToolRegistry.ALL.forEach { tool ->
                    val about = tool.about.replaceFirstChar { it.lowercase() }
                    SwitchRow(tool.label.lowercase(), tool.name !in disabled, about) {
                        settingsViewModel.setToolEnabled(tool.name, it)
                    }
                }
            }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
internal fun MemoryPage(chatViewModel: ChatViewModel) {
    val stored by chatViewModel.coreMemoryText.collectAsState()
    var draft by remember(stored) { mutableStateOf(stored) }
    var savedNote by remember(stored) { mutableStateOf(false) }
    LaunchedEffect(Unit) { chatViewModel.loadCoreMemory() }
    val tones = DaexTheme.colors.tones
    val dirty = draft != stored
    PageNote("What ICARUS remembers about you across chats on this phone. Edit freely; changes apply on the next turn.")
    Group {
        BasicTextField(
            value = draft,
            onValueChange = {
                draft = it
                savedNote = false
            },
            textStyle = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 13.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(DaexTheme.colors.icarus),
            modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).padding(16.dp),
            decorationBox = { field ->
                if (draft.isEmpty()) {
                    BasicText(
                        "nothing remembered yet",
                        style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 13.sp)
                    )
                }
                field()
            }
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WordButton(
            text = if (savedNote && !dirty) "saved" else "save",
            modifier = Modifier.fillMaxWidth(),
            strong = true,
            enabled = dirty
        ) {
            chatViewModel.saveCoreMemory(draft)
            savedNote = true
        }
    }
}

@Composable
internal fun DocumentsPage(chatViewModel: ChatViewModel) {
    val context = LocalContext.current
    val documents by chatViewModel.uploadedFiles.collectAsState()
    val isVectorizing by chatViewModel.isVectorizing.collectAsState()
    var removing by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        var fileName: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) fileName = c.getString(idx)
                }
            }
        }
        val name = fileName ?: uri.path?.substringAfterLast('/') ?: "uploaded_file"
        chatViewModel.uploadFile(uri, name)
    }
    PageNote(
        if (documents.isEmpty()) {
            "No documents yet. Upload a PDF or text file so ICARUS can search it on this phone."
        } else {
            "ICARUS can look things up in these. They stay on this phone."
        }
    )
    if (documents.isNotEmpty()) {
        Group {
            documents.forEach { name ->
                ListRow(name) { WordButton("remove", color = DaexTheme.colors.error) { removing = name } }
            }
        }
    }
    WordButton(
        text = if (isVectorizing) "indexing…" else "upload a document",
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        strong = documents.isEmpty(),
        enabled = !isVectorizing
    ) { picker.launch("*/*") }
    removing?.let { name ->
        ConfirmDialog(
            visible = true,
            title = "remove this document?",
            message = "ICARUS can no longer look things up in “$name”.",
            confirmLabel = "remove",
            onConfirm = { chatViewModel.deleteUploadedFile(name) },
            onDismiss = { removing = null }
        )
    }
}

private const val GIB = 1024.0 * 1024.0 * 1024.0

@Composable
internal fun PhonePage(settingsViewModel: SettingsViewModel) {
    val specs = settingsViewModel.deviceSpecs ?: return PageNote("This phone's details could not be read.")
    val gb = { bytes: Long -> String.format(Locale.US, "%.1f GB", bytes / GIB) }
    Spacer(Modifier.height(8.dp))
    Group {
        Fact("phone", "${specs.manufacturer} ${specs.model}")
        Fact("chip", specs.socModel.ifBlank { specs.hardware })
        Fact("board", specs.board)
        Fact("memory", gb(specs.totalRAM))
        Fact("free storage", gb(specs.freeStorage))
        Fact("Vulkan", if (specs.hasVulkan) "supported" else "not supported")
        Fact("NPU", if (specs.npuSupported) "ready" else "not available")
    }
}

@Composable
private fun Fact(name: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(name, style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.tones.tool))
        BasicText(value, style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.tones.white))
    }
}

@Composable
internal fun PageNote(text: String) {
    BasicText(
        text,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
        style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.tones.tool, lineHeight = 23.sp)
    )
}

@Composable
internal fun ClearHistoryRow(chatViewModel: ChatViewModel) {
    var asking by remember { mutableStateOf(false) }
    ListRow(
        "delete all chats",
        Modifier.clickable(role = Role.Button) { asking = true },
        "on this phone; the desktop's are kept",
        titleColor = DaexTheme.colors.error
    )
    ConfirmDialog(
        visible = asking,
        title = "delete all chats?",
        message = "Every chat on this phone is deleted. This can't be undone.",
        confirmLabel = "delete all",
        onConfirm = chatViewModel::deleteAllConversations,
        onDismiss = { asking = false }
    )
}

@Composable
internal fun HelpLinks(onReplayOnboarding: () -> Unit) {
    val context = LocalContext.current
    var changelog by remember { mutableStateOf(false) }
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    SectionLabel("help")
    Group {
        LinkRow("what's new", value = version?.let { "v$it" }) { changelog = true }
        LinkRow("replay the tour", onClick = onReplayOnboarding)
        LinkRow("share debug logs") { LogShareHelper.shareAppLogs(context) }
    }
    ChangelogModal(visible = changelog, onClose = { changelog = false })
}
