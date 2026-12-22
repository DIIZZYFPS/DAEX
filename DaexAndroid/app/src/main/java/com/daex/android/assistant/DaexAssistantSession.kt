package com.daex.android.assistant

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.daex.android.DaexApplication
import com.daex.android.MainActivity
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.Place
import com.daex.android.ui.theme.DaexAppTheme
import com.daex.android.ui.viewmodels.HapticType

/**
 * System-level overlay session invoked by Android's Digital Assistant trigger. Hosts the Compose
 * [AssistantOverlay] edge-to-edge over whatever app is open, receives [AssistScreenContext] and
 * screenshots, and shares [DaexApplication.container] with [MainActivity].
 */
@Suppress("TooManyFunctions")
class DaexAssistantSession(context: Context) : VoiceInteractionSession(context) {

    private val lifecycleOwner = OverlayLifecycleOwner { dismissSession() }
    private val app: DaexApplication get() = context.applicationContext as DaexApplication
    private val sessionVisible = mutableStateOf(false)
    private val invokeNonce = mutableIntStateOf(0)
    private val screenContext = mutableStateOf<AssistScreenContext?>(null)
    private var baselineMessageCount = 0
    private var handoffToApp = false

    override fun onCreate() {
        super.onCreate()
        lifecycleOwner.markStarted()
        configureEdgeToEdgeWindow()
    }

    override fun onCreateContentView(): View {
        val container = app.container
        configureEdgeToEdgeWindow()
        return ComposeView(context).apply {
            attachTreeOwners(this)
            setContent {
                val scheme by container.settingsViewModel.colorScheme.collectAsState()
                val dark by container.settingsViewModel.isDarkMode.collectAsState()
                DaexAppTheme(schemeName = scheme, isDark = dark) {
                    CompositionLocalProvider(
                        LocalOnBackPressedDispatcherOwner provides lifecycleOwner,
                        LocalTick provides { container.settingsViewModel.triggerHapticFeedback(type = HapticType.TICK) }
                    ) {
                        AssistantOverlay(
                            visible = sessionVisible.value,
                            invokeNonce = invokeNonce.intValue,
                            applyImePadding = false,
                            container = container,
                            screenContext = screenContext.value,
                            baselinePhoneMessages = baselineMessageCount,
                            onDismiss = { dismissSession() },
                            onOpenApp = { place -> openInDaex(place) }
                        )
                    }
                }
            }
        }
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        setUiEnabled(true)
        configureEdgeToEdgeWindow()
        app.container.setAssistantVisible(true)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        lifecycleOwner.markResumed()
        val container = app.container
        container.setAssistantVisible(true)
        container.settingsViewModel.triggerHapticFeedback(type = HapticType.TICK)
        screenContext.value = null
        handoffToApp = false
        baselineMessageCount = container.chatViewModel.messages.value.size
        invokeNonce.intValue += 1
        sessionVisible.value = true
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME
    }

    override fun onBackPressed() {
        lifecycleOwner.onBackPressedDispatcher.onBackPressed()
    }

    override fun onHandleAssist(state: AssistState) {
        super.onHandleAssist(state)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val extracted = runCatching {
            AssistScreenContext.extract(
                context = context,
                structure = state.assistStructure,
                content = state.assistContent,
                screenshot = screenContext.value?.screenshot
            )
        }.getOrNull()
        if (extracted != null) {
            screenContext.value = extracted
        }
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        super.onHandleScreenshot(screenshot)
        if (screenshot == null) return
        val existing = screenContext.value
        screenContext.value = existing?.copy(screenshot = screenshot)
            ?: AssistScreenContext(appLabel = "", packageName = "", screenshot = screenshot)
    }

    override fun onHide() {
        sessionVisible.value = false
        screenContext.value = null
        app.container.audioSessionViewModel.cancelVoiceInput()
        if (!handoffToApp) {
            app.container.chatViewModel.cancelGeneration()
            app.container.ttsViewModel.stopPlayback()
        }
        handoffToApp = false
        app.container.setAssistantVisible(false)
        lifecycleOwner.markPaused()
        super.onHide()
    }

    override fun onDestroy() {
        app.container.setAssistantVisible(false)
        lifecycleOwner.markDestroyed()
        super.onDestroy()
    }

    private fun configureEdgeToEdgeWindow() {
        val win = window?.window ?: return
        WindowCompat.setDecorFitsSystemWindows(win, false)
        win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        @Suppress("DEPRECATION")
        win.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        win.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        @Suppress("DEPRECATION")
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        attachTreeOwners(win.decorView)
    }

    private fun attachTreeOwners(view: View) {
        view.setViewTreeLifecycleOwner(lifecycleOwner)
        view.setViewTreeViewModelStoreOwner(lifecycleOwner)
        view.setViewTreeSavedStateRegistryOwner(lifecycleOwner)
        view.setViewTreeOnBackPressedDispatcherOwner(lifecycleOwner)
    }

    private fun dismissSession() {
        sessionVisible.value = false
        hide()
    }

    private fun openInDaex(place: Place) {
        val placeExtra = if (place == Place.DESK) MainActivity.PLACE_DESK else MainActivity.PLACE_PHONE
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_OPEN_PLACE, placeExtra)
        }
        handoffToApp = true
        context.startActivity(intent)
        dismissSession()
    }
}

private class OverlayLifecycleOwner(
    onBackFallback: () -> Unit
) : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner, OnBackPressedDispatcherOwner {

    private val registry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    private var restored = false

    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val onBackPressedDispatcher = OnBackPressedDispatcher(onBackFallback)

    fun markStarted() {
        if (!restored) {
            savedStateController.performRestore(null)
            restored = true
        }
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.STARTED
        }
    }

    fun markResumed() {
        markStarted()
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    fun markPaused() {
        if (registry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registry.currentState = Lifecycle.State.STARTED
        }
    }

    fun markDestroyed() {
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
        store.clear()
    }
}
