package com.daex.android

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.daex.android.data.CrashLogWriter
import com.daex.android.data.DaexMemory
import com.daex.android.data.DaexPreferences
import com.daex.android.data.DaexRagImpl
import com.daex.android.data.ModelManager
import com.daex.android.framework.DaexEmbedder
import com.daex.android.framework.DeviceService
import com.daex.android.framework.cards.CardActions
import com.daex.android.framework.tools.RuntimePermissions
import com.daex.android.ui.ChangelogModal
import com.daex.android.ui.ChatDrawer
import com.daex.android.ui.ChatPlaces
import com.daex.android.ui.CrashReportModal
import com.daex.android.ui.DeskScreen
import com.daex.android.ui.EnginesScreen
import com.daex.android.ui.ExecutionScreen
import com.daex.android.ui.LandingScreen
import com.daex.android.ui.SettingsScreen
import com.daex.android.ui.compareSemVer
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.pageTransition
import com.daex.android.ui.theme.DaexAppTheme
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import com.daex.android.ui.viewmodels.HapticType
import com.daex.android.ui.viewmodels.OnboardingViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen {
    LANDING, EXECUTION, GALLERY, SETTINGS, DESK;

    /** One of the two chats, which share the sidebar. */
    val isChat: Boolean get() = this == EXECUTION || this == DESK
}

/** How far in a screen is, for which side the next one comes from. */
private val Screen.depth: Int
    get() = when (this) {
        Screen.LANDING, Screen.EXECUTION, Screen.DESK -> 0
        Screen.SETTINGS -> 1
        Screen.GALLERY -> 2
    }

private val Place.screen: Screen
    get() = when (this) {
        Place.PHONE -> Screen.EXECUTION
        Place.DESK -> Screen.DESK
    }

/** Holds the app's long-lived ViewModels across configuration changes so the NPU engine isn't reloaded. */
@Suppress("LongParameterList")
internal class MainViewModelHolder(
    val settingsViewModel: SettingsViewModel,
    val ttsViewModel: TtsViewModel,
    val chatViewModel: ChatViewModel,
    val audioSessionViewModel: AudioSessionViewModel,
    val deskViewModel: DeskViewModel,
    val onboardingViewModel: OnboardingViewModel,
    val modelManager: ModelManager,
    val daexPreferences: DaexPreferences,
    val permissions: RuntimePermissions
) : ViewModel()

class MainActivity : ComponentActivity() {
    private var permissionAnswer: CompletableDeferred<Boolean>? = null
    private var permissionAsked = ""
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            permissionAnswer?.complete(granted[permissionAsked] == true)
        }

    /** Asks Android for a permission a tool needs, and waits for the user's answer. */
    private suspend fun askPermission(permission: String): Boolean = withContext(Dispatchers.Main) {
        permissionAnswer?.complete(false)
        val answer = CompletableDeferred<Boolean>()
        permissionAnswer = answer
        permissionAsked = permission
        // Android only asks for the precise location together with the rough one.
        val together = if (permission == Manifest.permission.ACCESS_FINE_LOCATION) {
            arrayOf(permission, Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            arrayOf(permission)
        }
        permissionLauncher.launch(together)
        answer.await()
    }

    override fun onDestroy() {
        // Nobody is left to answer: the tool goes on without the permission instead of waiting.
        permissionAnswer?.complete(false)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val holder = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    buildMainViewModelHolder(application as DaexApplication) as T
            }
        )[MainViewModelHolder::class.java]
        holder.permissions.ask = ::askPermission

        setContent {
            val daexPreferences = holder.daexPreferences
            val modelManager = holder.modelManager
            val settingsViewModel = holder.settingsViewModel
            val ttsViewModel = holder.ttsViewModel
            val chatViewModel = holder.chatViewModel
            val audioSessionViewModel = holder.audioSessionViewModel
            val deskViewModel = holder.deskViewModel
            val onboardingViewModel = holder.onboardingViewModel
            var currentScreen by remember { mutableStateOf<Screen?>(null) }
            // Which chat the other pages go back to: this phone's or the desktop's.
            var place by remember { mutableStateOf(Place.PHONE) }
            var galleryFrom by remember { mutableStateOf<Screen?>(null) }
            var savedPromptsVisible by remember { mutableStateOf(false) }
            val goTo = { to: Place ->
                place = to
                currentScreen = to.screen
            }
            val openGallery = {
                galleryFrom = currentScreen
                currentScreen = Screen.GALLERY
            }
            val closeGallery = {
                currentScreen = galleryFrom ?: place.screen
                galleryFrom = null
            }
            var pendingCrashFile by remember { mutableStateOf<File?>(null) }
            var autoChangelogVisible by remember { mutableStateOf(false) }
            var changelogSinceVersion by remember { mutableStateOf<String?>(null) }
            val isOnboardingReplay by onboardingViewModel.isReplayMode.collectAsState()

            LaunchedEffect(Unit) {
                val completed = onboardingViewModel.hasCompletedOnboarding.filterNotNull().first()
                currentScreen = if (completed) Screen.EXECUTION else Screen.LANDING
                pendingCrashFile = CrashLogWriter.findPendingCrashLog(applicationContext)

                val currentVersion = try {
                    packageManager.getPackageInfo(packageName, 0).versionName
                } catch (e: Exception) {
                    null
                }
                if (currentVersion != null) {
                    val lastSeen = daexPreferences.lastSeenVersionFlow.first()
                    if (lastSeen == null) {
                        daexPreferences.setLastSeenVersion(currentVersion)
                    } else if (compareSemVer(currentVersion, lastSeen) > 0) {
                        changelogSinceVersion = lastSeen
                        autoChangelogVisible = true
                        daexPreferences.setLastSeenVersion(currentVersion)
                    }
                }
            }
            
            val colorScheme by settingsViewModel.colorScheme.collectAsState()
            val isDarkMode by settingsViewModel.isDarkMode.collectAsState()

            SideEffect {
                val bar = if (isDarkMode) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDarkMode
                controller.isAppearanceLightNavigationBars = !isDarkMode
            }

            val screen = currentScreen
            if (screen == null) {
                Box(modifier = Modifier.fillMaxSize().background(DesignTokens.Surface.void))
                return@setContent
            }

            DaexAppTheme(
                schemeName = colorScheme,
                isDark = isDarkMode
            ) {
                CompositionLocalProvider(
                    LocalTick provides { settingsViewModel.triggerHapticFeedback(type = HapticType.TICK) }
                ) {
                    ChatDrawer(
                        place = place,
                        chatViewModel = chatViewModel,
                        deskViewModel = deskViewModel,
                        onPlace = goTo,
                        onOpenSavedPrompts = {
                            chatViewModel.refreshPinnedMessages()
                            savedPromptsVisible = true
                        },
                        onOpenEngines = openGallery,
                        onOpenSettings = { currentScreen = Screen.SETTINGS }
                    ) { sidebarOpen, openSidebar ->
                        AnimatedContent(
                            targetState = screen,
                            modifier = Modifier.background(DaexTheme.colors.background),
                            label = "screen_transition",
                            contentKey = { if (it.isChat) Screen.EXECUTION else it },
                            transitionSpec = { pageTransition(deeper = targetState.depth > initialState.depth) }
                        ) { targetScreen ->
                            when (targetScreen) {
                                Screen.LANDING -> {
                                    if (isOnboardingReplay) {
                                        BackHandler {
                                            onboardingViewModel.endReplay()
                                            currentScreen = Screen.SETTINGS
                                        }
                                    }
                                    LandingScreen(
                                        onContinue = {
                                            if (isOnboardingReplay) {
                                                onboardingViewModel.endReplay()
                                                currentScreen = Screen.SETTINGS
                                            } else {
                                                currentScreen = Screen.EXECUTION
                                            }
                                        },
                                        onUseDesktop = {
                                            if (isOnboardingReplay) {
                                                onboardingViewModel.endReplay()
                                            } else {
                                                onboardingViewModel.completeOnboarding()
                                            }
                                            deskViewModel.editAddress(true)
                                            goTo(Place.DESK)
                                        },
                                        onboardingViewModel = onboardingViewModel,
                                        settingsViewModel = settingsViewModel,
                                        modelManager = modelManager,
                                        isReplay = isOnboardingReplay
                                    )
                                }
                                Screen.EXECUTION, Screen.DESK -> {
                                    val isTalking by audioSessionViewModel.isLiveVoiceActive.collectAsState()
                                    ChatPlaces(place, goTo, canSwipe = !isTalking) { shown ->
                                        when (shown) {
                                            Place.PHONE -> {
                                                ExecutionScreen(
                                                    chatViewModel = chatViewModel,
                                                    audioSessionViewModel = audioSessionViewModel,
                                                    ttsViewModel = ttsViewModel,
                                                    settingsViewModel = settingsViewModel,
                                                    modelManager = modelManager,
                                                    onOpenGallery = openGallery,
                                                    onPlace = goTo,
                                                    onMenu = openSidebar,
                                                    savedPromptsVisible = savedPromptsVisible,
                                                    onSavedPromptsClose = { savedPromptsVisible = false }
                                                )
                                            }
                                            Place.DESK -> {
                                                val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
                                                DeskScreen(
                                                    deskViewModel = deskViewModel,
                                                    ttsViewModel = ttsViewModel,
                                                    isAuraEnabled = isAuraEnabled,
                                                    sidebarOpen = sidebarOpen,
                                                    onPlace = goTo,
                                                    onMenu = openSidebar
                                                )
                                            }
                                        }
                                    }
                                }
                                Screen.GALLERY -> {
                                    androidx.activity.compose.BackHandler {
                                        closeGallery()
                                    }
                                    EnginesScreen(
                                        settingsViewModel = settingsViewModel,
                                        modelManager = modelManager,
                                        onBack = { closeGallery() }
                                    )
                                }
                                Screen.SETTINGS -> {
                                    androidx.activity.compose.BackHandler {
                                        currentScreen = place.screen
                                    }
                                    SettingsScreen(
                                        settingsViewModel = settingsViewModel,
                                        ttsViewModel = ttsViewModel,
                                        chatViewModel = chatViewModel,
                                        deskViewModel = deskViewModel,
                                        onBack = { currentScreen = place.screen },
                                        onOpenGallery = openGallery,
                                        onOpenDesk = {
                                            deskViewModel.editAddress(true)
                                            goTo(Place.DESK)
                                        },
                                        onReplayOnboarding = {
                                            onboardingViewModel.startReplay()
                                            currentScreen = Screen.LANDING
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                pendingCrashFile?.let { crashFile ->
                    CrashReportModal(
                        crashFile = crashFile,
                        onDismiss = { pendingCrashFile = null }
                    )
                }

                ChangelogModal(
                    visible = autoChangelogVisible,
                    sinceVersion = changelogSinceVersion,
                    onClose = { autoChangelogVisible = false }
                )
            }
        }
    }
}

private fun buildMainViewModelHolder(application: DaexApplication): MainViewModelHolder {
    val appContext = application.applicationContext
    val boxStore = application.boxStore
    val deviceService = DeviceService(appContext)
    val modelManager = ModelManager(appContext)
    val daexEmbedder = DaexEmbedder(appContext, modelManager)
    val daexMemory = DaexMemory(boxStore, daexEmbedder, appContext)
    val permissions = RuntimePermissions(appContext)
    val daexService = com.daex.android.framework.EngineRouter(
        local = com.daex.android.framework.DaexServiceImpl(appContext, daexMemory, permissions),
        remote = com.daex.android.framework.remote.RemoteDaexService(appContext, daexMemory, permissions)
    )
    val daexCoreMemory = com.daex.android.framework.DaexCoreMemoryImpl(appContext)
    val daexRag = DaexRagImpl(appContext, boxStore, daexEmbedder)
    val daexPreferences = DaexPreferences(appContext)
    val settingsViewModel = SettingsViewModel(daexService, modelManager, deviceService, daexPreferences, appContext)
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
    return MainViewModelHolder(
        settingsViewModel = settingsViewModel,
        ttsViewModel = ttsViewModel,
        chatViewModel = chatViewModel,
        audioSessionViewModel = audioSessionViewModel,
        deskViewModel = deskViewModel,
        onboardingViewModel = onboardingViewModel,
        modelManager = modelManager,
        daexPreferences = daexPreferences,
        permissions = permissions
    )
}
