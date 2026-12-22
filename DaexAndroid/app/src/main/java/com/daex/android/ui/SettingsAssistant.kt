package com.daex.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.daex.android.assistant.DaexVoiceInteractionService
import com.daex.android.framework.desk.DeskCompanionService
import com.daex.android.ui.components.Choices
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LinkRow
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.SwitchRow
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel

private const val IDLE_FIVE_MIN = 5
private const val IDLE_TEN_MIN = 10
private const val IDLE_THIRTY_MIN = 30
private val IDLE_OPTIONS = listOf(0 to "never", IDLE_FIVE_MIN to "5m", IDLE_TEN_MIN to "10m", IDLE_THIRTY_MIN to "30m")

@Suppress("FunctionNaming")
@Composable
internal fun AssistantPage(
    settingsViewModel: SettingsViewModel,
    deskViewModel: DeskViewModel,
    onPreviewOverlay: () -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var isDefault by remember { mutableStateOf(DaexVoiceInteractionService.isDefaultAssistant(context)) }
    var screenAnalysis by remember { mutableStateOf(DaexVoiceInteractionService.isScreenAnalysisEnabled(context)) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDefault = DaexVoiceInteractionService.isDefaultAssistant(context)
                screenAnalysis = DaexVoiceInteractionService.isScreenAnalysisEnabled(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    PageNote(
        if (isDefault && !screenAnalysis) {
            "Turn on \"Use text from screen\" and \"Analyze on-screen images\" in your default assistant " +
                "settings to unlock real-pixel distortion and screen context over every app."
        } else {
            "Set DAEX as your phone's digital assistant to summon ICARUS from the side key or corner " +
                "swipe with screen context."
        }
    )

    SectionLabel("system assistant")
    Group {
        LinkRow(
            title = "default digital assistant",
            about = "lets Android open DAEX over any app with screen context",
            value = when {
                !isDefault -> "set up"
                !screenAnalysis -> "enable screen analysis"
                else -> "active"
            }
        ) {
            DaexVoiceInteractionService.openAssistantSettings(context)
        }
        ListRow(
            title = "overlay preview",
            about = "try the floating invoke sheet right here"
        ) {
            WordButton("preview", strong = true, onClick = onPreviewOverlay)
        }
    }

    BackgroundMemorySection(settingsViewModel, deskViewModel)
}

@Suppress("FunctionNaming")
@Composable
private fun BackgroundMemorySection(settingsViewModel: SettingsViewModel, deskViewModel: DeskViewModel) {
    val context = LocalContext.current
    val bgWatch by deskViewModel.backgroundWatchEnabled.collectAsState()
    val deskAddress by deskViewModel.address.collectAsState()
    val idleMinutes by settingsViewModel.idleUnloadMinutes.collectAsState()
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            deskViewModel.setBackgroundWatchEnabled(true)
            DeskCompanionService.sync(context, true)
        }
    }

    SectionLabel("background & memory")
    Group {
        SwitchRow(
            title = "watch desktop in background",
            checked = bgWatch,
            about = if (deskAddress.isBlank()) {
                "pair a desktop first to receive approval notifications"
            } else {
                "approve Desk tools and get finished alerts while DAEX is closed"
            },
            onChange = { enable ->
                if (!enable) {
                    deskViewModel.setBackgroundWatchEnabled(false)
                    DeskCompanionService.sync(context, false)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    deskViewModel.setBackgroundWatchEnabled(true)
                    DeskCompanionService.sync(context, true)
                }
            }
        )
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            ListRow(
                title = "unload local engine when idle",
                about = "frees ~2.7 GB RAM in the background and reloads on invoke"
            ) {}
            Choices(
                options = IDLE_OPTIONS,
                picked = idleMinutes,
                onPick = settingsViewModel::setIdleUnloadMinutes,
                modifier = Modifier.padding(horizontal = 16.dp),
                fill = true
            )
        }
    }
}
