package com.daex.android.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.daex.android.AppContainer
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.desk.DeskLink
import com.daex.android.ui.components.Place
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.VoiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val REVEAL_MS = 320
private const val CARD_ENTER_FADE_MS = 240
private const val EXIT_SLIDE_MS = 240
private const val EXIT_FADE_MS = 220
private const val DISMISS_DURATION_MS = 290L
private const val IME_CLEARANCE_MS = 180
private const val IME_CLEARANCE_DP = 48
private const val DEFAULT_BOTTOM_PAD_DP = 14
private const val DESK_PREVIEW_MESSAGES = 4

private data class QueuedOverlayPrompt(
    val text: String,
    val speak: Boolean,
    val screenContext: String?,
    val screenshot: Bitmap?
)

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
@Composable
fun AssistantOverlay(
    visible: Boolean,
    container: AppContainer,
    screenContext: AssistScreenContext?,
    baselinePhoneMessages: Int,
    onDismiss: () -> Unit,
    onOpenApp: (Place) -> Unit,
    invokeNonce: Int = 0,
    applyImePadding: Boolean = true
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val chat = container.chatViewModel
    val settings = container.settingsViewModel
    val audio = container.audioSessionViewModel
    val tts = container.ttsViewModel
    val desk = container.deskViewModel

    val modelStatus by settings.modelStatus.collectAsState()
    val modelError by settings.errorMessage.collectAsState()
    val currentModel by settings.currentModel.collectAsState()
    val downloadedModels by settings.downloadedModelIds.collectAsState()
    val phoneMessages by chat.messages.collectAsState()
    val isGenerating by chat.isGenerating.collectAsState()
    val tokenSpeed by chat.tokenSpeed.collectAsState()
    val voiceState by audio.voiceState.collectAsState()
    val voiceAmplitude by audio.voiceAmplitude.collectAsState()
    val isTtsEnabled by tts.isTtsEnabled.collectAsState()
    val isTtsDownloaded by tts.isTtsDownloaded.collectAsState()
    val deskLink by desk.link.collectAsState()
    val deskMessages by desk.messages.collectAsState()
    val deskBusy by desk.isBusy.collectAsState()
    val deskAddress by desk.address.collectAsState()

    var target by remember { mutableStateOf(Place.PHONE) }
    var inputText by remember(visible, invokeNonce) { mutableStateOf("") }
    var screenAttached by remember(screenContext) { mutableStateOf(screenContext != null) }
    var deskTurnSent by remember(visible, invokeNonce) { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    var exiting by remember(visible, invokeNonce) { mutableStateOf(false) }
    var dismissJob by remember { mutableStateOf<Job?>(null) }
    var submitJob by remember { mutableStateOf<Job?>(null) }
    var queuedPrompt by remember(visible, invokeNonce) { mutableStateOf<QueuedOverlayPrompt?>(null) }

    LaunchedEffect(visible) { entered = visible }
    LaunchedEffect(invokeNonce) {
        dismissJob?.cancel()
        dismissJob = null
        submitJob?.cancel()
        submitJob = null
        exiting = false
    }

    LaunchedEffect(modelStatus, isGenerating, queuedPrompt) {
        val pending = queuedPrompt ?: return@LaunchedEffect
        when {
            modelStatus == ModelStatus.READY && !isGenerating -> {
                queuedPrompt = null
                val bmp = pending.screenshot
                if (bmp != null) {
                    submitJob?.cancel()
                    submitJob = scope.launch {
                        try {
                            val savedPath = withContext(Dispatchers.IO) {
                                com.daex.android.framework.VisionImageHelper.saveBitmapToCache(context, bmp)
                            }
                            chat.submitPrompt(
                                pending.text,
                                speakReply = pending.speak,
                                screenContext = pending.screenContext,
                                imagePath = savedPath
                            )
                        } finally {
                            submitJob = null
                        }
                    }
                } else {
                    chat.submitPrompt(
                        pending.text,
                        speakReply = pending.speak,
                        screenContext = pending.screenContext
                    )
                }
            }
            modelStatus == ModelStatus.ERROR -> {
                queuedPrompt = null
            }
        }
    }

    val requestDismiss: () -> Unit = {
        if (!exiting) {
            queuedPrompt = null
            submitJob?.cancel()
            submitJob = null
            audio.cancelVoiceInput()
            chat.cancelGeneration()
            tts.stopPlayback()
            if (target == Place.DESK && deskBusy) desk.stop()
            focusManager.clearFocus()
            keyboard?.hide()
            exiting = true
            dismissJob?.cancel()
            dismissJob = scope.launch {
                delay(DISMISS_DURATION_MS)
                onDismiss()
            }
        }
    }

    val openAppAndClear: (Place) -> Unit = { place ->
        dismissJob?.cancel()
        dismissJob = null
        queuedPrompt = null
        submitJob?.cancel()
        submitJob = null
        audio.cancelVoiceInput()
        focusManager.clearFocus()
        keyboard?.hide()
        onOpenApp(place)
    }

    DisposableEffect(visible, target) {
        val holdsDesk = visible && target == Place.DESK && deskAddress.isNotBlank()
        if (holdsDesk) desk.acquireLink()
        onDispose { if (holdsDesk) desk.releaseLink() }
    }

    val submit: (String, Boolean) -> Unit = { raw, speak ->
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            val ctx = screenContext?.takeIf { screenAttached }?.toPromptContext()
            if (target == Place.PHONE) {
                val bmp = screenContext?.takeIf { screenAttached }?.screenshot
                val hasModel = currentModel != null || downloadedModels.isNotEmpty()
                val canWarm = modelStatus == ModelStatus.LOADING ||
                    (modelStatus == ModelStatus.NOT_DOWNLOADED && hasModel)
                if (modelStatus == ModelStatus.READY && !isGenerating) {
                    inputText = ""
                    focusManager.clearFocus()
                    keyboard?.hide()
                    if (bmp != null) {
                        submitJob?.cancel()
                        submitJob = scope.launch {
                            try {
                                val savedPath = withContext(Dispatchers.IO) {
                                    com.daex.android.framework.VisionImageHelper.saveBitmapToCache(context, bmp)
                                }
                                chat.submitPrompt(
                                    clean,
                                    speakReply = speak,
                                    screenContext = ctx,
                                    imagePath = savedPath
                                )
                            } finally {
                                submitJob = null
                            }
                        }
                    } else {
                        chat.submitPrompt(clean, speakReply = speak, screenContext = ctx)
                    }
                } else if (canWarm) {
                    settings.ensureLoaded()
                    queuedPrompt = QueuedOverlayPrompt(clean, speak, ctx, bmp)
                    inputText = ""
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            } else {
                val payload = if (ctx != null) "$ctx\n\n$clean" else clean
                if (desk.send(payload)) {
                    inputText = ""
                    focusManager.clearFocus()
                    keyboard?.hide()
                    deskTurnSent = true
                }
            }
        }
    }

    val toggleVoice = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val speak = isTtsEnabled && isTtsDownloaded && target == Place.PHONE
            audio.toggleVoiceInput(
                onTextResult = { recognized -> submit(recognized, speak) },
                onPartialResult = { partial -> inputText = partial }
            )
        }
    }

    LaunchedEffect(visible, invokeNonce) {
        if (visible && voiceState == VoiceState.IDLE) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) toggleVoice()
        }
    }

    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler(enabled = visible) {
            if (voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING) {
                audio.cancelVoiceInput()
            } else {
                requestDismiss()
            }
        }
    }

    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val bottomPad by animateDpAsState(
        targetValue = if (!applyImePadding && imeVisible) IME_CLEARANCE_DP.dp else DEFAULT_BOTTOM_PAD_DP.dp,
        animationSpec = tween(durationMillis = IME_CLEARANCE_MS, easing = FastOutSlowInEasing),
        label = "overlay_ime_clearance"
    )

    val listening = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
    val isBusy = if (target == Place.PHONE) isGenerating else deskBusy
    val isWarming = target == Place.PHONE && modelStatus == ModelStatus.LOADING
    val shownMessages = if (target == Place.PHONE) {
        phoneMessages.drop(baselinePhoneMessages.coerceAtMost(phoneMessages.size))
    } else if (deskTurnSent) {
        deskMessages.takeLast(DESK_PREVIEW_MESSAGES)
    } else {
        emptyList()
    }
    val cardOpen = shownMessages.isNotEmpty() || isBusy || queuedPrompt != null ||
        (target == Place.PHONE && modelStatus == ModelStatus.ERROR)
    val statusLabel = overlayCardStatus(target, modelStatus, isGenerating, tokenSpeed, deskLink, deskBusy)

    Box(modifier = Modifier.fillMaxSize()) {
        WavefrontScreenBackdrop(
            screenshot = screenContext?.screenshot,
            invokeNonce = invokeNonce,
            active = listening || isBusy,
            amplitude = voiceAmplitude,
            exiting = exiting
        )

        // Tap anywhere outside the floating voice monitor / card to dismiss
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = requestDismiss
                )
        )

        AnimatedVisibility(
            visible = entered && !exiting,
            enter = slideInVertically(
                initialOffsetY = { it / 2 },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f)
            ) + fadeIn(tween(REVEAL_MS)),
            exit = slideOutVertically(
                targetOffsetY = { it / 2 },
                animationSpec = tween(EXIT_SLIDE_MS, easing = FastOutSlowInEasing)
            ) + fadeOut(tween(EXIT_FADE_MS)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .then(if (applyImePadding) Modifier.imePadding() else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = bottomPad)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = cardOpen,
                    enter = expandVertically(
                        expandFrom = Alignment.Bottom,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.88f)
                    ) + fadeIn(tween(CARD_ENTER_FADE_MS)),
                    exit = shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = tween(EXIT_SLIDE_MS)) +
                        fadeOut(tween(EXIT_FADE_MS))
                ) {
                    ExpandedAssistantCard(
                        messages = shownMessages,
                        isPhone = target == Place.PHONE,
                        isBusy = isBusy || queuedPrompt != null,
                        statusLabel = statusLabel,
                        tokenSpeed = tokenSpeed,
                        queuedPromptText = queuedPrompt?.text,
                        errorText = if (target == Place.PHONE && modelStatus == ModelStatus.ERROR) modelError else null,
                        onAnswerCard = { msg, card, accept ->
                            chat.answerCard(msg, card, accept)
                            if (accept && card.kind.opensExternalApp) requestDismiss()
                        },
                        onChooseCard = { msg, card -> chat.chooseOnCard(msg, card) },
                        onOpenApp = { openAppAndClear(target) },
                        onDismiss = requestDismiss
                    )
                }

                ContextAndPlaceRow(
                    screenContext = screenContext,
                    screenAttached = screenAttached,
                    onToggleScreen = { screenAttached = !screenAttached },
                    target = target,
                    hasDesk = deskAddress.isNotBlank(),
                    onTarget = { target = it }
                )

                SleekVoiceMonitorPill(
                    text = inputText,
                    onTextChange = { inputText = it },
                    voiceState = voiceState,
                    amplitude = voiceAmplitude,
                    isBusy = isBusy,
                    isWarming = isWarming,
                    canSend = target == Place.DESK ||
                        modelStatus == ModelStatus.READY ||
                        modelStatus == ModelStatus.LOADING ||
                        (
                            modelStatus == ModelStatus.NOT_DOWNLOADED &&
                                (currentModel != null || downloadedModels.isNotEmpty())
                            ),
                    onSend = { submit(inputText, false) },
                    onStop = { if (target == Place.PHONE) chat.cancelGeneration() else desk.stop() },
                    onToggleVoice = toggleVoice
                )
            }
        }
    }
}

private val ActionCard.Kind.opensExternalApp: Boolean
    get() = this == ActionCard.Kind.RIDE ||
        this == ActionCard.Kind.DIRECTIONS ||
        this == ActionCard.Kind.PLACES ||
        this == ActionCard.Kind.EVENT ||
        this == ActionCard.Kind.EMAIL ||
        this == ActionCard.Kind.APP ||
        this == ActionCard.Kind.MEDIA

@Suppress("LongParameterList")
private fun overlayCardStatus(
    target: Place,
    modelStatus: ModelStatus,
    isGenerating: Boolean,
    tokenSpeed: Double,
    deskLink: DeskLink,
    deskBusy: Boolean
): String = when {
    target == Place.DESK -> when {
        deskBusy -> "desk · working"
        deskLink is DeskLink.Following -> "desk"
        else -> "desk · connecting"
    }
    isGenerating && tokenSpeed > 0 -> "$tokenSpeed tok/s"
    isGenerating -> "thinking"
    modelStatus == ModelStatus.LOADING -> "warming"
    else -> ""
}
