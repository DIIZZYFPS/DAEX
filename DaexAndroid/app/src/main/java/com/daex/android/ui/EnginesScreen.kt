package com.daex.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.daex.android.data.ModelManager
import com.daex.android.domain.Model
import com.daex.android.domain.ModelBank
import com.daex.android.framework.BackendType
import com.daex.android.ui.components.ConfirmDialog
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.PageHeader
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.SettingsViewModel

/** The engines this phone can run: the ones it has, then the ones it can download. */
@Composable
fun EnginesScreen(settingsViewModel: SettingsViewModel, modelManager: ModelManager, onBack: () -> Unit) {
    val downloaded by settingsViewModel.downloadedModelIds.collectAsState()
    val message by settingsViewModel.errorMessage.collectAsState()
    var deleting by remember { mutableStateOf<Model?>(null) }
    val specs = settingsViewModel.deviceSpecs
    val fitting = remember(specs) {
        ModelBank.generativeModels.filter {
            it.targetHardware == null || isTargetHardwareCompatible(it.targetHardware, specs)
        }
    }
    LaunchedEffect(Unit) { settingsViewModel.refreshDownloadedModels() }
    val (here, available) = fitting.partition { it.id in downloaded }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        PageHeader("engines", onBack)
        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            message?.let { item { Warning(it) } }
            if (here.isNotEmpty()) {
                item { SectionLabel("on this phone") }
                items(here, key = { it.id }) { EngineCard(it, true, settingsViewModel, modelManager) { deleting = it } }
            }
            if (available.isNotEmpty()) {
                item { SectionLabel("to download") }
                items(available, key = { it.id }) { EngineCard(it, false, settingsViewModel, modelManager) {} }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    deleting?.let { model ->
        ConfirmDialog(
            visible = true,
            title = "delete this engine?",
            message = "${model.shortName} frees ${sizeText(model.size)}. Your chats stay, " +
                "and it can be downloaded again.",
            confirmLabel = "delete",
            onConfirm = { settingsViewModel.deleteModel(model) },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun Warning(text: String) {
    BasicText(
        text,
        style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.warning, lineHeight = 20.sp),
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun EngineCard(
    model: Model,
    isHere: Boolean,
    settingsViewModel: SettingsViewModel,
    modelManager: ModelManager,
    onDelete: () -> Unit
) {
    val tones = DaexTheme.colors.tones
    val current by settingsViewModel.currentModel.collectAsState()
    val status by settingsViewModel.modelStatus.collectAsState()
    val progress by settingsViewModel.downloadProgress.collectAsState()
    val downloadingId by settingsViewModel.downloadingModelId.collectAsState()
    var missing by remember(model) { mutableStateOf<String?>(null) }
    LaunchedEffect(model, isHere) {
        val spec = modelManager.checkSpecSupport(model)
        missing = when {
            isHere -> null
            !spec.hasEnoughRAM -> "needs ${sizeText(model.requiredRAM)} of memory, more than this phone has"
            !spec.hasEnoughStorage ->
                "free up ${modelManager.formatBytes((model.size - spec.freeSpace).coerceAtLeast(0))} to download it"
            else -> null
        }
    }
    val download = rememberDownload { settingsViewModel.loadModel(model) }
    val isDownloading = downloadingId == model.id
    Group {
        Column(
            modifier = Modifier.padding(16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // The same model can be listed twice: built for any phone, and for this one's chip.
            val build = if (runsOn(model) == "NPU") " for NPU" else ""
            BasicText(model.shortName + build, style = DaexTheme.typography.body1.copy(color = tones.white, fontSize = 17.sp))
            BasicText(about(model), style = DaexTheme.typography.body2.copy(color = tones.body, lineHeight = 20.sp))
            BasicText(
                "${sizeText(model.size)} · runs on ${runsOn(model)}",
                style = DaexTheme.typography.mono.copy(color = tones.tool)
            )
            missing?.let { Warning(it) }
            if (isDownloading) Progress(progress)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                val busy = status == ModelStatus.LOADING || downloadingId != null
                when {
                    isDownloading -> WordButton("cancel", onClick = settingsViewModel::cancelDownload)
                    isHere -> {
                        val inUse = current?.id == model.id && status == ModelStatus.READY
                        WordButton("delete", enabled = !busy, color = DaexTheme.colors.error, onClick = onDelete)
                        WordButton(if (inUse) "in use" else "use", strong = !inUse, enabled = !busy && !inUse) {
                            settingsViewModel.loadModel(model)
                        }
                    }
                    else -> {
                        val fits = missing == null
                        WordButton("download", strong = true, enabled = !busy && fits, onClick = download)
                    }
                }
            }
        }
    }
}

private const val PERCENT = 100f

@Composable
private fun Progress(percent: Int) {
    val colors = DaexTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        BasicText("downloading, $percent%", style = DaexTheme.typography.mono.copy(color = colors.tones.white))
        Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(hairline())) {
            Box(Modifier.fillMaxWidth(percent / PERCENT).fillMaxHeight().background(colors.primary))
        }
    }
}

/** Starts a download, asking first to show its progress as a notification. It goes on either way. */
@Composable
private fun rememberDownload(start: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
                ask.launch(permission)
            }
        }
        start()
    }
}

/** What sets it apart from the others, for choosing. */
private fun about(model: Model): String = when {
    model.supportedBackends == listOf(BackendType.NPU) ->
        "Built for this phone's AI chip: faster and cooler. Experimental."
    model.sizeName == "E4B" -> "Larger: better answers, slower, and needs more memory."
    else -> "Smaller and quick. The one to start with."
}

private fun isTargetHardwareCompatible(targetHardware: String, specs: com.daex.android.framework.DeviceSpecs?): Boolean {
    if (specs == null) return false
    val target = targetHardware.lowercase().trim()

    // 1. Primary Check: Direct SoC Model comparison (Android 12+)
    val soc = specs.socModel.lowercase().trim()
    if (soc.isNotEmpty()) {
        if (soc.contains(target) || target.contains(soc)) return true
    }

    // 2. Fallback Check: Model, Board, and Hardware heuristics
    val board = specs.board.lowercase().trim()
    val hardware = specs.hardware.lowercase().trim()
    val model = specs.model.lowercase().trim()

    return when (target) {
        "sm8850" -> {
            listOf("sm8850", "canoe", "cliffs").any { board.contains(it) } ||
                hardware.contains("sm8850") || model.contains("s948")
        }
        "sm8750" -> {
            board.contains("sm8750") || board.contains("sun") || hardware.contains("sm8750") || model.contains("s938")
        }
        "sm8650" -> {
            board.contains("sm8650") || board.contains("pineapple") || hardware.contains("sm8650") || model.contains("s928")
        }
        "tensor g5" -> {
            board.contains("g5") || hardware.contains("g5") || (hardware.contains("tensor") && board.contains("laguna"))
        }
        else -> {
            board.contains(target) || hardware.contains(target) || model.contains(target)
        }
    }
}
