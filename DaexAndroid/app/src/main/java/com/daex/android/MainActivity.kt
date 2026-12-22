package com.daex.android

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.daex.android.assistant.AssistScreenContext
import com.daex.android.assistant.AssistantOverlay
import com.daex.android.data.CrashLogWriter
import com.daex.android.framework.desk.DeskCompanionService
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
import com.daex.android.ui.viewmodels.HapticType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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

class MainActivity : ComponentActivity() {
    private val pendingOpenPlace = MutableStateFlow<Place?>(null)
    private val pendingSharedText = MutableStateFlow<String?>(null)
    private val pendingSharedImage = MutableStateFlow<android.net.Uri?>(null)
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

    override fun onStart() {
        super.onStart()
        (application as DaexApplication).container.setActivityForeground(true)
    }

    override fun onStop() {
        (application as DaexApplication).container.setActivityForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeOpenPlace(intent)
    }

    override fun onDestroy() {
        // Nobody is left to answer: the tool goes on without the permission instead of waiting.
        permissionAnswer?.complete(false)
        super.onDestroy()
    }

    private fun consumeOpenPlace(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN_PLACE)) {
            PLACE_DESK -> pendingOpenPlace.value = Place.DESK
            PLACE_PHONE -> pendingOpenPlace.value = Place.PHONE
        }
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                pendingSharedText.value = text
                pendingOpenPlace.value = Place.PHONE
            }
            val uri = androidx.core.content.IntentCompat.getParcelableExtra(
                intent,
                Intent.EXTRA_STREAM,
                android.net.Uri::class.java
            )
            if (uri != null) {
                pendingSharedImage.value = uri
                pendingOpenPlace.value = Place.PHONE
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        consumeOpenPlace(intent)

        val container = (application as DaexApplication).container
        container.permissions.ask = ::askPermission

        setContent {
            val daexPreferences = container.daexPreferences
            val modelManager = container.modelManager
            val settingsViewModel = container.settingsViewModel
            val ttsViewModel = container.ttsViewModel
            val chatViewModel = container.chatViewModel
            val audioSessionViewModel = container.audioSessionViewModel
            val deskViewModel = container.deskViewModel
            val onboardingViewModel = container.onboardingViewModel
            var currentScreen by remember { mutableStateOf<Screen?>(null) }
            // Which chat the other pages go back to: this phone's or the desktop's.
            var place by remember { mutableStateOf(Place.PHONE) }
            var galleryFrom by remember { mutableStateOf<Screen?>(null) }
            var savedPromptsVisible by remember { mutableStateOf(false) }
            var assistantPreviewVisible by remember { mutableStateOf(false) }
            var assistantPreviewBase by remember { mutableIntStateOf(0) }
            var assistantPreviewNonce by remember { mutableIntStateOf(0) }
            var assistantPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
            val requestedPlace by pendingOpenPlace.collectAsState()
            val sharedText by pendingSharedText.collectAsState()
            val sharedImage by pendingSharedImage.collectAsState()
            LaunchedEffect(sharedImage) {
                val uri = sharedImage ?: return@LaunchedEffect
                chatViewModel.attachImageFromUri(uri)
                pendingSharedImage.value = null
            }
            val goTo = { to: Place ->
                place = to
                currentScreen = to.screen
            }
            LaunchedEffect(requestedPlace, currentScreen) {
                val target = requestedPlace ?: return@LaunchedEffect
                if (currentScreen != null && currentScreen != Screen.LANDING) {
                    goTo(target)
                    pendingOpenPlace.value = null
                }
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
                if (daexPreferences.backgroundDeskWatchFlow.first()) {
                    DeskCompanionService.sync(applicationContext, true)
                }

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
                                                    onSavedPromptsClose = { savedPromptsVisible = false },
                                                    sharedText = sharedText,
                                                    onSharedTextConsumed = { pendingSharedText.value = null }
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
                                                    onMenu = openSidebar,
                                                    audioSessionViewModel = audioSessionViewModel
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
                                        },
                                        onPreviewAssistant = {
                                            assistantPreviewBase = chatViewModel.messages.value.size
                                            assistantPreviewNonce += 1
                                            capturePreviewBitmap { captured ->
                                                assistantPreviewBitmap = captured
                                                assistantPreviewVisible = true
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (assistantPreviewVisible) {
                        val sampleContext = remember(assistantPreviewBitmap) {
                            AssistScreenContext(
                                appLabel = "Settings",
                                packageName = packageName,
                                visibleText = "Assistant preview with live screen distortion.",
                                screenshot = assistantPreviewBitmap
                            )
                        }
                        AssistantOverlay(
                            visible = assistantPreviewVisible,
                            invokeNonce = assistantPreviewNonce,
                            container = container,
                            screenContext = sampleContext,
                            baselinePhoneMessages = assistantPreviewBase,
                            onDismiss = {
                                audioSessionViewModel.cancelVoiceInput()
                                assistantPreviewVisible = false
                                assistantPreviewBitmap = null
                            },
                            onOpenApp = { targetPlace ->
                                audioSessionViewModel.cancelVoiceInput()
                                assistantPreviewVisible = false
                                assistantPreviewBitmap = null
                                goTo(targetPlace)
                            }
                        )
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

    private fun capturePreviewBitmap(onDone: (Bitmap?) -> Unit) {
        val view = window.decorView
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) {
            onDone(null)
            return
        }
        runCatching {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            PixelCopy.request(
                window,
                bitmap,
                { result -> onDone(if (result == PixelCopy.SUCCESS) bitmap else null) },
                Handler(Looper.getMainLooper())
            )
        }.onFailure { onDone(null) }
    }

    companion object {
        const val EXTRA_OPEN_PLACE = "open_place"
        const val PLACE_PHONE = "phone"
        const val PLACE_DESK = "desk"
    }
}
