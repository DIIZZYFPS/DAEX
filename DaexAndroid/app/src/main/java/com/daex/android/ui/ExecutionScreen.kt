package com.daex.android.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.daex.android.data.ModelManager
import com.daex.android.domain.ModelBank
import com.daex.android.ui.components.ChatTopBar
import com.daex.android.ui.components.Place
import com.daex.android.ui.icarus.ICARUS_DOT_DP
import com.daex.android.ui.icarus.IcarusMood
import com.daex.android.ui.icarus.rememberIcarusArt
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import com.daex.android.ui.viewmodels.VoiceState

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod", "MagicNumber")
@Composable
fun ExecutionScreen(
    chatViewModel: ChatViewModel,
    audioSessionViewModel: AudioSessionViewModel,
    ttsViewModel: TtsViewModel,
    settingsViewModel: SettingsViewModel,
    @Suppress("UNUSED_PARAMETER") modelManager: ModelManager,
    onOpenGallery: () -> Unit,
    onPlace: (Place) -> Unit,
    onMenu: () -> Unit,
    savedPromptsVisible: Boolean,
    onSavedPromptsClose: () -> Unit,
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {}
) {
    val messages by chatViewModel.messages.collectAsState()
    val isGenerating by chatViewModel.isGenerating.collectAsState()
    val modelStatus by settingsViewModel.modelStatus.collectAsState()
    val downloadProgress by settingsViewModel.downloadProgress.collectAsState()
    val currentModel by settingsViewModel.currentModel.collectAsState()
    val tokenSpeed by chatViewModel.tokenSpeed.collectAsState()
    val hardwareState by settingsViewModel.hardwareState.collectAsState()
    val errorMessage by settingsViewModel.errorMessage.collectAsState()
    val isReasoningEnabled by settingsViewModel.isReasoningEnabled.collectAsState()
    val isVectorizing by chatViewModel.isVectorizing.collectAsState()
    val indexingProgress by chatViewModel.indexingProgress.collectAsState()
    val pendingImagePath by chatViewModel.pendingImagePath.collectAsState()
    val uploadedFiles by chatViewModel.uploadedFiles.collectAsState()
    val attachedFiles by chatViewModel.attachedFiles.collectAsState()
    val downloadedModelIds by settingsViewModel.downloadedModelIds.collectAsState()
    val pinnedMessages by chatViewModel.pinnedMessages.collectAsState()
    val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
    val voiceState by audioSessionViewModel.voiceState.collectAsState()
    val voiceAmplitude by audioSessionViewModel.voiceAmplitude.collectAsState()
    val isTtsEnabled by ttsViewModel.isTtsEnabled.collectAsState()
    val isTtsDownloaded by ttsViewModel.isTtsDownloaded.collectAsState()
    val speakingMessageId by ttsViewModel.speakingMessageId.collectAsState()

    val context = LocalContext.current
    val listState = rememberLazyListState()
    var autoScrollEnabled by remember { mutableStateOf(true) }
    var inputText by remember { mutableStateOf("") }
    var selectorVisible by remember { mutableStateOf(false) }
    var documentLibraryVisible by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf(ModelBank.generativeModels.first()) }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
            layoutInfo.totalItemsCount == 0 || lastVisible == null ||
                lastVisible.index >= layoutInfo.totalItemsCount - 1
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            val startOffset = listState.firstVisibleItemScrollOffset
            val startIndex = listState.firstVisibleItemIndex
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    if (index < startIndex || (index == startIndex && offset < startOffset)) {
                        autoScrollEnabled = false
                    }
                }
        }
    }
    LaunchedEffect(isAtBottom) { if (isAtBottom) autoScrollEnabled = true }
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            inputText = if (inputText.isBlank()) sharedText else "$inputText\n$sharedText"
            onSharedTextConsumed()
        }
    }
    LaunchedEffect(Unit) {
        chatViewModel.refreshUploadedFiles()
        settingsViewModel.refreshDownloadedModels()
    }

    val lastContent = messages.lastOrNull()?.content.orEmpty()
    val lastCards = messages.lastOrNull()?.cards?.size ?: 0
    LaunchedEffect(messages.size, isGenerating, lastContent, lastCards) {
        val shouldScroll = isGenerating || isAtBottom
        if (messages.isNotEmpty() && autoScrollEnabled && shouldScroll) {
            listState.animateScrollToItem(messages.size)
        }
    }

    val isModelThinking = remember(messages, isGenerating) {
        val last = messages.lastOrNull()
        isGenerating && last != null && last.role == "model" &&
            last.content.isEmpty() && !last.thoughtContent.isNullOrEmpty()
    }

    val sensorManager = remember(context) { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val accelerometer = remember(sensorManager) { sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    val icarus = rememberIcarusArt(running = isAuraEnabled)

    DisposableEffect(isAuraEnabled, accelerometer, icarus) {
        if (!isAuraEnabled || accelerometer == null) return@DisposableEffect onDispose {}
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                event?.let {
                    tiltX += 0.1f * (it.values[0] - tiltX)
                    tiltY += 0.1f * (it.values[1] - tiltY)
                    icarus?.tilt(it.values[0], it.values[1])
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        onDispose { sensorManager.unregisterListener(listener) }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "AuraPulse")
    val auraScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "AuraScale"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * kotlin.math.PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "WavePhase"
    )
    val auraColor by animateColorAsState(
        targetValue = when {
            modelStatus == ModelStatus.ERROR -> DaexTheme.colors.error
            isModelThinking || isGenerating -> DaexTheme.colors.icarus
            modelStatus == ModelStatus.LOADING || modelStatus == ModelStatus.DOWNLOADING || isVectorizing ->
                DaexTheme.colors.warning
            else -> DaexTheme.colors.primary
        },
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "AuraColor"
    )
    val centerAlpha by animateFloatAsState(
        targetValue = when {
            isModelThinking -> 0.28f
            isGenerating -> 0.22f
            else -> 0.16f
        },
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "AuraAlpha"
    )
    val scrollRadiusMultiplier by animateFloatAsState(
        targetValue = if (listState.isScrollInProgress) 1.15f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "AuraScrollRadius"
    )
    val voiceModeProgress by animateFloatAsState(
        targetValue = if (voiceState == VoiceState.LISTENING) 1f else 0f,
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "VoiceModeProgress"
    )
    val smoothedAmplitude by animateFloatAsState(
        targetValue = voiceAmplitude,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "SmoothedAmplitude"
    )

    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { chatViewModel.attachImageFromUri(it) }
    }
    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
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
        chatViewModel.uploadFile(uri, fileName ?: uri.path?.substringAfterLast('/') ?: "uploaded_file")
    }

    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    val startVoiceAssistant = {
        val speakReplies = isTtsEnabled && isTtsDownloaded
        audioSessionViewModel.toggleVoiceInput(
            onTextResult = { recognized ->
                val clean = recognized.trim()
                if (clean.isNotEmpty() && modelStatus == ModelStatus.READY && !isGenerating) {
                    inputText = ""
                    chatViewModel.submitPrompt(clean, speakReply = speakReplies)
                }
            },
            onPartialResult = { partial -> inputText = partial }
        )
    }
    BackHandler(enabled = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING) {
        audioSessionViewModel.cancelVoiceInput()
    }
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            settingsViewModel.triggerHapticFeedback(context)
            startVoiceAssistant()
        } else {
            android.widget.Toast.makeText(
                context,
                "Microphone permission is required for voice input.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    val isModelReady = modelStatus == ModelStatus.READY
    val statusBadgeText = when {
        isVectorizing -> "indexing"
        isGenerating && tokenSpeed > 0 -> "$tokenSpeed tok/s"
        isGenerating -> "thinking"
        modelStatus == ModelStatus.LOADING -> "loading"
        modelStatus == ModelStatus.DOWNLOADING -> "$downloadProgress%"
        else -> hardwareState
    }
    val statusColor = when (modelStatus) {
        ModelStatus.ERROR -> DaexTheme.colors.error
        ModelStatus.DOWNLOADING, ModelStatus.LOADING -> DaexTheme.colors.warning
        ModelStatus.READY -> when {
            isVectorizing -> DaexTheme.colors.warning
            isGenerating -> DaexTheme.colors.icarus
            else -> DaexTheme.colors.success
        }
        else -> DaexTheme.colors.warning
    }
    val primaryColorVal = DaexTheme.colors.primary
    val icarusMood = IcarusMood(
        working = isGenerating || isModelThinking || isVectorizing,
        burn = if (modelStatus == ModelStatus.ERROR) 0.9f else 0f,
        voice = false
    )
    SideEffect { icarus?.mood = icarusMood }
    val icarusAlpha by animateFloatAsState(
        targetValue = if (messages.isEmpty()) 0.55f else 0.3f,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "IcarusAlpha"
    )
    val icarusRamp = DaexTheme.colors.ramp
    val icarusBurn = DaexTheme.colors.burn

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DaexTheme.colors.background)
                .drawBehind {
                    if (isAuraEnabled) {
                        val maxShift = 35.dp.toPx()
                        val shiftX = (-tiltX * 4.5f.dp.toPx()).coerceIn(-maxShift, maxShift)
                        val shiftY = (tiltY * 4.5f.dp.toPx()).coerceIn(-maxShift, maxShift)
                        val scrollVal = listState.firstVisibleItemIndex * 200f + listState.firstVisibleItemScrollOffset
                        val scrollShiftY = kotlin.math.sin(scrollVal * 0.002f) * 25.dp.toPx()
                        val rightCenter = Offset(
                            size.width * 0.85f + shiftX,
                            size.height * 0.35f + shiftY + scrollShiftY
                        )
                        val rightRadius = size.width * 0.8f * auraScale * scrollRadiusMultiplier
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    auraColor.copy(alpha = centerAlpha * (1f - voiceModeProgress)),
                                    auraColor.copy(alpha = centerAlpha * 0.4f * (1f - voiceModeProgress)),
                                    Color.Transparent
                                ),
                                center = rightCenter,
                                radius = rightRadius
                            ),
                            center = rightCenter,
                            radius = rightRadius
                        )
                        val leftCenter = Offset(
                            size.width * 0.15f + shiftX,
                            size.height * 0.75f + shiftY - scrollShiftY
                        )
                        val leftRadius = size.width * 0.6f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    primaryColorVal.copy(alpha = 0.08f * (1f - voiceModeProgress)),
                                    Color.Transparent
                                ),
                                center = leftCenter,
                                radius = leftRadius
                            ),
                            center = leftCenter,
                            radius = leftRadius
                        )
                    }
                    if (isAuraEnabled && icarus != null) {
                        icarus.frame.longValue
                        icarus.draw(this, icarusRamp, icarusBurn, icarusAlpha, ICARUS_DOT_DP.dp.toPx())
                    }
                }
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.ime)
        ) {
            ChatTopBar(
                place = Place.PHONE,
                onPlace = onPlace,
                onMenu = {
                    settingsViewModel.triggerHapticFeedback(context)
                    onMenu()
                },
                onNew = chatViewModel::clearMessages,
                canStartNew = messages.isNotEmpty() && !isGenerating
            )
            EngineLine(currentModel, statusBadgeText, statusColor, !isGenerating && !isVectorizing) {
                settingsViewModel.triggerHapticFeedback(context)
                selectorVisible = true
            }
            if (!isModelReady) {
                val wanted = currentModel ?: selectedModel
                val missing = !wanted.isRemote && wanted.id !in downloadedModelIds
                EngineStatusBanner(
                    modelStatus = modelStatus,
                    downloadProgress = downloadProgress,
                    errorMessage = errorMessage,
                    wantedModel = wanted,
                    isMissingLocally = missing,
                    onRetry = { settingsViewModel.loadModel(wanted) },
                    onLoad = { settingsViewModel.loadModel(wanted) },
                    onOpenGallery = onOpenGallery
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                if (messages.isEmpty()) {
                    val emptySubtitle = when (modelStatus) {
                        ModelStatus.READY -> "ICARUS is ready"
                        ModelStatus.LOADING -> "loading the engine…"
                        ModelStatus.DOWNLOADING -> "downloading engine · $downloadProgress%"
                        ModelStatus.ERROR -> errorMessage ?: "engine error"
                        else -> "choose an engine to begin"
                    }
                    EmptyChatHero(subtitle = emptySubtitle)
                } else {
                    PhoneMessageList(
                        messages = messages,
                        listState = listState,
                        isGenerating = isGenerating,
                        tokenSpeed = tokenSpeed,
                        speakingMessageId = speakingMessageId,
                        onOpenShown = { chatViewModel.openShown(it) },
                        onAnswerCard = { msg, card, accept -> chatViewModel.answerCard(msg, card, accept) },
                        onChooseCard = { msg, card -> chatViewModel.chooseOnCard(msg, card) },
                        onSpeak = { ttsViewModel.speakMessage(it) },
                        onTogglePin = { chatViewModel.togglePin(it) },
                        onCopy = {
                            settingsViewModel.triggerHapticFeedback(context)
                            clipboardManager.setText(AnnotatedString(it))
                        },
                        onRetry = { chatViewModel.retryLastResponse() },
                        onEditLast = { chatViewModel.popLastTurnForEdit()?.let { inputText = it } }
                    )
                }
            }
            PhoneComposer(
                inputText = inputText,
                onInputChange = { inputText = it },
                pendingImagePath = pendingImagePath,
                onClearPendingImage = { chatViewModel.clearPendingImage() },
                attachedFiles = attachedFiles,
                isVectorizing = isVectorizing,
                indexingProgress = indexingProgress,
                isReasoningEnabled = isReasoningEnabled,
                onToggleReasoning = {
                    settingsViewModel.triggerHapticFeedback(context)
                    settingsViewModel.toggleReasoning()
                },
                isGenerating = isGenerating,
                isModelReady = isModelReady,
                voiceState = voiceState,
                voiceModeProgress = voiceModeProgress,
                smoothedAmplitude = smoothedAmplitude,
                wavePhase = wavePhase,
                auraColor = auraColor,
                onOpenAttachments = {
                    settingsViewModel.triggerHapticFeedback(context)
                    documentLibraryVisible = true
                },
                onStopGenerating = {
                    settingsViewModel.triggerHapticFeedback(context)
                    chatViewModel.cancelGeneration()
                    messages.lastOrNull { it.role == "user" }?.let { inputText = it.content }
                },
                onSend = {
                    settingsViewModel.triggerHapticFeedback(context)
                    chatViewModel.submitPrompt(inputText)
                    inputText = ""
                },
                onVoiceAction = {
                    settingsViewModel.triggerHapticFeedback(context)
                    val isDictating = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
                    if (isDictating) {
                        startVoiceAssistant()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            startVoiceAssistant()
                        } else {
                            recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
            )
        }
        EnginePicker(
            visible = selectorVisible,
            settingsViewModel = settingsViewModel,
            onPicked = { selectedModel = it },
            onOpenEngines = {
                selectorVisible = false
                onOpenGallery()
            },
            onClose = { selectorVisible = false }
        )
        SavedPromptLibraryModal(
            visible = savedPromptsVisible,
            onClose = onSavedPromptsClose,
            pinnedMessages = pinnedMessages,
            onUsePrompt = { msg ->
                onSavedPromptsClose()
                settingsViewModel.triggerHapticFeedback(context)
                inputText = msg.content
            },
            onUnpin = { msg -> chatViewModel.togglePin(msg) }
        )
        DocumentLibraryModal(
            visible = documentLibraryVisible,
            onClose = { documentLibraryVisible = false },
            uploadedFiles = uploadedFiles,
            attachedFiles = attachedFiles,
            onToggleAttachment = { chatViewModel.toggleAttachedFile(it) },
            onDeleteFromLibrary = { chatViewModel.deleteUploadedFile(it) },
            onUploadNew = { filePickerLauncher.launch("*/*") },
            onAttachPhoto = {
                documentLibraryVisible = false
                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )
    }
}
