package com.daex.android

import android.content.Context
import com.daex.android.data.DaexMemory
import com.daex.android.data.DaexPreferences
import com.daex.android.data.DaexRagImpl
import com.daex.android.data.ModelManager
import com.daex.android.framework.DaexCoreMemoryImpl
import com.daex.android.framework.DaexEmbedder
import com.daex.android.framework.DaexServiceImpl
import com.daex.android.framework.DeviceService
import com.daex.android.framework.EngineRouter
import com.daex.android.framework.cards.CardActions
import com.daex.android.framework.remote.RemoteDaexService
import com.daex.android.framework.tools.RuntimePermissions
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.OnboardingViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import io.objectbox.BoxStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val MINUTE_MS = 60_000L

/**
 * Process-scoped dependency container shared by [MainActivity], the Digital Assistant overlay
 * (`DaexAssistantSession`), and the background Desk companion (`DeskCompanionService`). Keeping
 * one engine, one ObjectBox store, and one Desk WebSocket avoids double-loading a 2.7 GB model
 * and keeps conversations and approvals synchronized across surfaces.
 */
class AppContainer(appContext: Context, boxStore: BoxStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val deviceService = DeviceService(appContext)
    val modelManager = ModelManager(appContext)
    val daexEmbedder = DaexEmbedder(appContext, modelManager)
    val daexMemory = DaexMemory(boxStore, daexEmbedder, appContext)
    val permissions = RuntimePermissions(appContext)
    val daexService = EngineRouter(
        local = DaexServiceImpl(appContext, daexMemory, permissions),
        remote = RemoteDaexService(appContext, daexMemory, permissions)
    )
    val daexCoreMemory = DaexCoreMemoryImpl(appContext)
    val daexRag = DaexRagImpl(appContext, boxStore, daexEmbedder)
    val daexPreferences = DaexPreferences(appContext)

    val settingsViewModel = SettingsViewModel(
        daexService = daexService,
        modelManager = modelManager,
        deviceService = deviceService,
        preferences = daexPreferences,
        context = appContext
    )
    val ttsViewModel = TtsViewModel(modelManager, daexPreferences, appContext)
    val chatViewModel = ChatViewModel(
        daexService = daexService,
        modelManager = modelManager,
        daexMemory = daexMemory,
        daexCoreMemory = daexCoreMemory,
        preferences = daexPreferences,
        daexRag = daexRag,
        context = appContext,
        settingsViewModel = settingsViewModel,
        ttsViewModel = ttsViewModel,
        cardActions = CardActions(appContext, permissions)
    )
    val audioSessionViewModel = AudioSessionViewModel(appContext, chatViewModel, ttsViewModel)
    val deskViewModel = DeskViewModel(preferences = daexPreferences, appContext = appContext)
    val onboardingViewModel = OnboardingViewModel(preferences = daexPreferences)

    private val _isActivityForeground = MutableStateFlow(false)
    val isActivityForeground: StateFlow<Boolean> = _isActivityForeground.asStateFlow()

    private val _isAssistantVisible = MutableStateFlow(false)
    val isAssistantVisible: StateFlow<Boolean> = _isAssistantVisible.asStateFlow()

    private var idleUnloadJob: Job? = null

    fun setActivityForeground(visible: Boolean) {
        if (_isActivityForeground.value == visible) return
        _isActivityForeground.value = visible
        updateIdleTimer()
    }

    fun setAssistantVisible(visible: Boolean) {
        if (_isAssistantVisible.value == visible) return
        _isAssistantVisible.value = visible
        updateIdleTimer()
    }

    private fun updateIdleTimer() {
        val active = _isActivityForeground.value || _isAssistantVisible.value
        if (active) {
            idleUnloadJob?.cancel()
            idleUnloadJob = null
            settingsViewModel.ensureLoaded()
        } else {
            val minutes = settingsViewModel.idleUnloadMinutes.value
            idleUnloadJob?.cancel()
            if (minutes > 0) {
                idleUnloadJob = scope.launch {
                    delay(minutes * MINUTE_MS)
                    if (!_isActivityForeground.value && !_isAssistantVisible.value) {
                        settingsViewModel.releaseForIdle()
                    }
                }
            }
        }
    }
}
