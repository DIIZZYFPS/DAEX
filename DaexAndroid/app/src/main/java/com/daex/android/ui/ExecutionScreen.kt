package com.daex.android.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.data.ModelManager
import com.daex.android.domain.ModelBank
import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard
import com.daex.android.ui.components.*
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun TelemetryTicker(systemState: String) {
    AnimatedContent(
        targetState = systemState,
        transitionSpec = {
            (slideInVertically { height -> height } + fadeIn(tween(300))).togetherWith(
                slideOutVertically { height -> -height } + fadeOut(tween(300))
            )
        },
        label = "telemetry_ticker"
    ) { stateText ->
        BasicText(
            text = stateText,
            style = DaexTheme.typography.mono.copy(
                color = DaexTheme.colors.tones.dim,
                fontSize = 11.sp
            ),
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
fun ExecutionScreen(
    chatViewModel: ChatViewModel,
    audioSessionViewModel: AudioSessionViewModel,
    ttsViewModel: TtsViewModel,
    settingsViewModel: SettingsViewModel,
    modelManager: ModelManager,
    onOpenGallery: () -> Unit,
    onPlace: (Place) -> Unit,
    onMenu: () -> Unit,
    /** The saved prompts, which the sidebar opens over this screen. */
    savedPromptsVisible: Boolean,
    onSavedPromptsClose: () -> Unit,
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {}
) {
    val messages by chatViewModel.messages.collectAsState()
    val isGenerating by chatViewModel.isGenerating.collectAsState()
    val isReflecting by chatViewModel.isReflecting.collectAsState()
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
    var documentLibraryVisible by remember { mutableStateOf(false) }
    val pinnedMessages by chatViewModel.pinnedMessages.collectAsState()
    val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
    val voiceState by audioSessionViewModel.voiceState.collectAsState()
    val voiceAmplitude by audioSessionViewModel.voiceAmplitude.collectAsState()
    val selectedBackend by settingsViewModel.selectedBackend.collectAsState()
    val isVoiceSessionActive by audioSessionViewModel.isLiveVoiceActive.collectAsState()
    val isTtsEnabled by ttsViewModel.isTtsEnabled.collectAsState()
    val isTtsDownloaded by ttsViewModel.isTtsDownloaded.collectAsState()
    val speakingMessageId by ttsViewModel.speakingMessageId.collectAsState()
    
    val context = LocalContext.current

    val listState = rememberLazyListState()
    var autoScrollEnabled by remember { mutableStateOf(true) }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visibleItemsInfo = layoutInfo.visibleItemsInfo
            if (layoutInfo.totalItemsCount == 0) return@derivedStateOf true
            val lastVisibleItem = visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisibleItem.index >= layoutInfo.totalItemsCount - 1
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
    
    LaunchedEffect(isAtBottom) {
        if (isAtBottom) {
            autoScrollEnabled = true
        }
    }

    val isModelThinking = remember(messages, isGenerating) {
        val lastMsg = messages.lastOrNull()
        isGenerating && lastMsg != null && lastMsg.role == "model" && lastMsg.content.isEmpty() && !lastMsg.thoughtContent.isNullOrEmpty()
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
                    val rawX = it.values[0]
                    val rawY = it.values[1]
                    tiltX = tiltX + 0.1f * (rawX - tiltX)
                    tiltY = tiltY + 0.1f * (rawY - tiltY)
                    icarus?.tilt(rawX, rawY)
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
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "AuraScale"
    )

    val auraColor by animateColorAsState(
        targetValue = when {
            modelStatus == ModelStatus.ERROR -> DaexTheme.colors.error
            isModelThinking || isGenerating -> DaexTheme.colors.icarus
            modelStatus == ModelStatus.LOADING || modelStatus == ModelStatus.DOWNLOADING || isReflecting || isVectorizing -> DaexTheme.colors.warning
            else -> DaexTheme.colors.primary
        },
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "AuraColor"
    )

    val centerAlpha by animateFloatAsState(
        targetValue = when {
            isModelThinking -> 0.28f
            isGenerating -> 0.22f
            else -> 0.16f
        },
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "AuraAlpha"
    )

    val isScrolling = listState.isScrollInProgress
    val scrollRadiusMultiplier by animateFloatAsState(
        targetValue = if (isScrolling) 1.15f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "AuraScrollRadius"
    )

    var inputText by remember { mutableStateOf("") }
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            inputText = if (inputText.isBlank()) sharedText else "$inputText\n$sharedText"
            onSharedTextConsumed()
        }
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { chatViewModel.attachImageFromUri(it) }
    }
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current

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
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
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

    val voiceModeProgress by animateFloatAsState(
        targetValue = if (voiceState == VoiceState.LISTENING) 1f else 0f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "VoiceModeProgress"
    )


    val smoothedAmplitude by animateFloatAsState(
        targetValue = voiceAmplitude,
        animationSpec = spring(
            dampingRatio = 0.8f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "SmoothedAmplitude"
    )

    val liveOverlayAlpha by animateFloatAsState(
        targetValue = if (isVoiceSessionActive) 1f else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "LiveOverlayAlpha"
    )

    val liveAuraColor by animateColorAsState(
        targetValue = when (voiceState) {
            VoiceState.SPEAKING   -> DaexTheme.colors.icarus
            VoiceState.PROCESSING -> DaexTheme.colors.ramp[1]
            VoiceState.LISTENING  -> DaexTheme.colors.primary
            else                  -> DaexTheme.colors.primary
        },
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "LiveAuraColor"
    )

    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * kotlin.math.PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )

    var selectorVisible by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            try {
                var fileName: String? = null
                if (uri.scheme == "content") {
                    val cursor = context.contentResolver.query(uri, null, null, null, null)
                    cursor?.use { c ->
                        if (c.moveToFirst()) {
                            val displayNameIndex = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (displayNameIndex != -1) {
                                fileName = c.getString(displayNameIndex)
                            }
                        }
                    }
                }
                if (fileName == null) fileName = uri.path?.substringAfterLast('/')
                val finalFileName = fileName ?: "uploaded_file"
                
                chatViewModel.uploadFile(uri, finalFileName)
            } catch (e: Exception) {
                android.util.Log.e("ExecutionScreen", "Failed to initiate file upload", e)
            }
        }
    }

    LaunchedEffect(Unit) {
        chatViewModel.refreshUploadedFiles()
        settingsViewModel.refreshDownloadedModels()
    }
    var selectedModel by remember { mutableStateOf(ModelBank.generativeModels.first()) }
    
    val lastMessageContent = messages.lastOrNull()?.content ?: ""

    val lastMessageCards = messages.lastOrNull()?.cards?.size ?: 0

    LaunchedEffect(messages.size, isGenerating, lastMessageContent, lastMessageCards) {
        if (messages.isNotEmpty() && autoScrollEnabled) {
            if (isGenerating || isAtBottom) {
                listState.animateScrollToItem(messages.size)
            }
        }
    }

    val isModelReady = modelStatus == ModelStatus.READY

    val statusBadgeText = when {
        isVectorizing -> "indexing"
        isReflecting -> "summarising earlier turns"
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
            isReflecting -> DaexTheme.colors.warning
            isGenerating -> DaexTheme.colors.icarus
            else -> DaexTheme.colors.success
        }
        else -> DaexTheme.colors.warning
    }

    val primaryColorVal = DaexTheme.colors.primary

    // Icarus falls behind the conversation (debug builds, which carry maps.png). He is the aura:
    // he works when the model works, burns on errors and while summarising, and speech ripples
    // through him. Off with the ambient aura setting.
    val icarusMood = IcarusMood(
        working = isGenerating || isModelThinking || isReflecting || isVectorizing,
        burn = when {
            modelStatus == ModelStatus.ERROR -> 0.9f
            isReflecting -> 0.6f
            else -> 0f
        },
        voice = isVoiceSessionActive && voiceState == VoiceState.SPEAKING
    )
    SideEffect { icarus?.mood = icarusMood }
    val icarusAlpha by animateFloatAsState(
        targetValue = when {
            isVoiceSessionActive -> 0.9f
            messages.isEmpty() -> 0.55f
            else -> 0.3f
        },
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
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
                        // DIIZZY: Read tilt state strictly in draw phase to avoid composition thrashing
                        val maxShiftX = 35.dp.toPx()
                        val maxShiftY = 35.dp.toPx()
                        val shiftX = (-tiltX * 4.5f.dp.toPx()).coerceIn(-maxShiftX, maxShiftX)
                        val shiftY = (tiltY * 4.5f.dp.toPx()).coerceIn(-maxShiftY, maxShiftY)

                        val scrollVal = listState.firstVisibleItemIndex * 200f + listState.firstVisibleItemScrollOffset
                        val scrollSine = kotlin.math.sin(scrollVal * 0.002f)
                        val scrollShiftY = scrollSine * 25.dp.toPx()

                        val rightCenter = Offset(
                            x = size.width * 0.85f + shiftX, 
                            y = size.height * 0.35f + shiftY + scrollShiftY
                        )
                        val rightBaseRadius = size.width * 0.8f
                        val rightRadius = rightBaseRadius * auraScale * scrollRadiusMultiplier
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
                            x = size.width * 0.15f + shiftX, 
                            y = size.height * 0.75f + shiftY - scrollShiftY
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
                        icarus.frame.longValue // redraw every frame without recomposing
                        icarus.draw(this, icarusRamp, icarusBurn, icarusAlpha, ICARUS_DOT_DP.dp.toPx())
                    }

                    if (liveOverlayAlpha > 0f) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.38f
                        val radius = size.width * 1.1f * auraScale
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    liveAuraColor.copy(alpha = 0.30f * liveOverlayAlpha),
                                    liveAuraColor.copy(alpha = 0.08f * liveOverlayAlpha),
                                    Color.Transparent
                                ),
                                center = Offset(cx, cy),
                                radius = radius
                            ),
                            center = Offset(cx, cy),
                            radius = radius
                        )
                        val cx2 = size.width * 0.85f
                        val cy2 = size.height * 0.7f
                        val r2 = size.width * 0.6f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    liveAuraColor.copy(alpha = 0.10f * liveOverlayAlpha),
                                    Color.Transparent
                                ),
                                center = Offset(cx2, cy2),
                                radius = r2
                            ),
                            center = Offset(cx2, cy2),
                            radius = r2
                        )
                    }
                }
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.ime)
        ) {
            Column(modifier = Modifier.graphicsLayer { alpha = 1f - liveOverlayAlpha }) {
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
                val canSwitch = !isGenerating && !isReflecting && !isVectorizing
                EngineLine(currentModel, statusBadgeText, statusColor, canSwitch) {
                    settingsViewModel.triggerHapticFeedback(context)
                    selectorVisible = true
                }
            }

            if (!isModelReady) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DaexTheme.colors.warning.copy(alpha = 0.08f))
                        .border(width = 0.5.dp, color = DaexTheme.colors.warning.copy(alpha = 0.2f))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    when (modelStatus) {
                        ModelStatus.DOWNLOADING -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DaexTheme.colors.warning)
                                BasicText(text = "downloading model, $downloadProgress%", style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(DaexTheme.colors.warning.copy(alpha = 0.15f))) {
                                Box(modifier = Modifier.fillMaxWidth(downloadProgress / 100f).fillMaxHeight().background(DaexTheme.colors.warning))
                            }
                        }
                        ModelStatus.LOADING -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DaexLoader(size = 16.dp)
                                BasicText(text = "loading the engine", style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp))
                            }
                        }
                        ModelStatus.ERROR -> {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                BasicText(text = errorMessage ?: "model error", modifier = Modifier.weight(1f), style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.error, fontSize = 12.sp))
                                BasicText(text = "retry", modifier = Modifier.clickable { (currentModel ?: selectedModel).let { settingsViewModel.loadModel(it) } }, style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.primary, fontSize = 12.sp))
                            }
                        }
                        else -> {
                            // Loading an engine that isn't here would start a download of gigabytes.
                            val wanted = currentModel ?: selectedModel
                            val none = !wanted.isRemote && wanted.id !in downloadedModelIds
                            Box(modifier = Modifier.fillMaxWidth().clickable {
                                if (none) onOpenGallery() else settingsViewModel.loadModel(wanted)
                            }, contentAlignment = Alignment.Center) {
                                BasicText(text = if (none) "${wanted.shortName} isn't on this phone, tap to get an engine" else "engine not loaded, tap to load", style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp))
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                Box(modifier = Modifier.fillMaxSize()) {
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
                        val visibleMessages = messages.filter { !it.content.startsWith(COMPACTION_PREFIX) }
                        val lastModelId = visibleMessages.lastOrNull { it.role == "model" }?.id
                        val lastUserId = visibleMessages.lastOrNull { it.role == "user" }?.id
                        // Consecutive work lines (tool steps, memory, compaction) collapse into one
                        // expandable line, like the TUI's single live line.
                        val rows = remember(visibleMessages) {
                            val grouped = mutableListOf<List<Message>>()
                            for (m in visibleMessages) {
                                val last = grouped.lastOrNull()
                                if (m.role == "system" && last != null && last.first().role == "system") {
                                    grouped[grouped.lastIndex] = last + m
                                } else {
                                    grouped += listOf(m)
                                }
                            }
                            grouped
                        }
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                    .drawWithContent {
                                        drawContent()
                                        val fadePx = 16.dp.toPx().coerceAtMost(size.height)
                                        if (fadePx > 0f) {
                                            drawRect(
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(Color.Transparent, Color.Black),
                                                    startY = 0f,
                                                    endY = fadePx
                                                ),
                                                size = Size(size.width, fadePx),
                                                blendMode = BlendMode.DstIn
                                            )
                                        }
                                    },
                                contentPadding = PaddingValues(bottom = 16.dp, top = 16.dp)
                            ) {
                                items(rows) { group ->
                                    val msg = group.first()
                                    if (msg.role == "system") {
                                        WorkLines(group)
                                        return@items
                                    }
                                    val isLastModel = msg.id == lastModelId
                                    val isLastUser = msg.id == lastUserId
                                    MessageLine(
                                        message = msg,
                                        isLastModel = isLastModel,
                                        isGenerating = isGenerating,
                                        tokenSpeed = tokenSpeed,
                                        onCard = { card, accept ->
                                            if (card.state == ActionCard.State.SHOWN) {
                                                chatViewModel.openShown(card)
                                            } else {
                                                chatViewModel.answerCard(msg, card, accept)
                                            }
                                        },
                                        onChoose = { card -> chatViewModel.chooseOnCard(msg, card) },
                                        isSpeaking = msg.id == speakingMessageId,
                                        onSpeak = if (msg.role != "model") null else {
                                            { ttsViewModel.speakMessage(msg, false) }
                                        },
                                        onTogglePin = if (msg.role == "user" || msg.role == "model") {
                                            { chatViewModel.togglePin(msg) }
                                        } else null,
                                        onCopy = if (msg.content.isNotBlank()) {
                                            {
                                                settingsViewModel.triggerHapticFeedback(context)
                                                clipboardManager.setText(
                                                    androidx.compose.ui.text.AnnotatedString(msg.content)
                                                )
                                            }
                                        } else null,
                                        onRetry = if (isLastModel && !isGenerating) {
                                            { chatViewModel.retryLastResponse() }
                                        } else null,
                                        onEdit = if (isLastUser && !isGenerating) {
                                            {
                                                chatViewModel.popLastTurnForEdit()?.let { inputText = it }
                                            }
                                        } else null
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(1.dp).fillMaxWidth()) }
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 14.dp, start = 16.dp, end = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pendingImagePath != null) {
                        val thumbPath = pendingImagePath.orEmpty()
                        val thumbBmp by produceState<android.graphics.Bitmap?>(initialValue = null, thumbPath) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { android.graphics.BitmapFactory.decodeFile(thumbPath) }.getOrNull()
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(HAIRLINE_DP.dp, hairline(), RoundedCornerShape(10.dp))
                                .clickable { chatViewModel.clearPendingImage() }
                        ) {
                            thumbBmp?.let { bmp ->
                                androidx.compose.foundation.Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "remove attached image",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            BasicText(
                                text = "×",
                                style = DaexTheme.typography.mono.copy(color = Color.White, fontSize = 11.sp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                                    .padding(horizontal = 4.dp)
                            )
                        }
                    }
                    if (attachedFiles.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(attachedFiles.size) { index ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(DaexTheme.colors.primary.copy(alpha = 0.12f))
                                        .border(
                                            HAIRLINE_DP.dp,
                                            DaexTheme.colors.primary.copy(alpha = 0.3f),
                                            RoundedCornerShape(16.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    BasicText(
                                        text = attachedFiles[index],
                                        style = DaexTheme.typography.caption.copy(color = DaexTheme.colors.primary)
                                    )
                                }
                            }
                        }
                    } else if (isVectorizing) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = DaexTheme.colors.warning,
                                strokeWidth = 2.dp
                            )
                            BasicText(
                                text = indexingProgress?.let { (c, t) -> "indexing $c/$t" } ?: "indexing file",
                                style = DaexTheme.typography.caption.copy(color = DaexTheme.colors.warning)
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isReasoningEnabled) {
                                    DaexTheme.colors.primary.copy(alpha = 0.15f)
                                } else {
                                    DaexTheme.colors.onSurface.copy(alpha = 0.08f)
                                }
                            )
                            .border(
                                HAIRLINE_DP.dp,
                                if (isReasoningEnabled) DaexTheme.colors.primary else hairline(),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                settingsViewModel.triggerHapticFeedback(context)
                                settingsViewModel.toggleReasoning()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isReasoningEnabled) {
                                            DaexTheme.colors.primary
                                        } else {
                                            DaexTheme.colors.onSurface.copy(alpha = 0.4f)
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            BasicText(
                                text = if (isReasoningEnabled) "reasoning" else "fast",
                                style = DaexTheme.typography.mono.copy(
                                    color = if (isReasoningEnabled) {
                                        DaexTheme.colors.primary
                                    } else {
                                        DaexTheme.colors.tones.tool
                                    },
                                    fontSize = 10.sp
                                )
                            )
                        }
                    }
                }

                val isDictating = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp, max = 200.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(DaexTheme.colors.surface.copy(alpha = 0.92f))
                        .drawBehind {
                            if (voiceModeProgress > 0f) {
                                drawVoiceWaveform(
                                    phase = wavePhase,
                                    amplitude = smoothedAmplitude.coerceAtLeast(0.15f),
                                    color = auraColor,
                                    alpha = voiceModeProgress
                                )
                            }
                        }
                        .border(
                            width = if (isDictating) 1.dp else HAIRLINE_DP.dp,
                            color = if (isDictating) auraColor.copy(alpha = 0.65f) else hairline(),
                            shape = RoundedCornerShape(28.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DaexButton(
                            onClick = {
                                settingsViewModel.triggerHapticFeedback(context)
                                documentLibraryVisible = true
                            },
                            enabled = !isGenerating && !isVectorizing && isModelReady && !isDictating,
                            modifier = Modifier.size(40.dp),
                            backgroundColor = Color.Transparent,
                            useDefaultPadding = false,
                            shape = CircleShape
                        ) {
                            BasicText(
                                text = "+",
                                style = DaexTheme.typography.body1.copy(
                                    color = DaexTheme.colors.tones.soft,
                                    fontSize = 20.sp
                                )
                            )
                        }
                        val placeholderText = when {
                            !isModelReady -> "engine not loaded"
                            voiceState == VoiceState.LISTENING -> "listening… tap stop to send"
                            voiceState == VoiceState.PROCESSING -> "transcribing…"
                            else -> "ask ICARUS"
                        }
                        DaexTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = placeholderText,
                            enabled = !isGenerating && isModelReady && !isDictating,
                            backgroundColor = Color.Transparent,
                            minLines = 1,
                            maxLines = 6
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        val actionActive = isGenerating || isDictating || isModelReady
                        DaexButton(
                            onClick = {
                                settingsViewModel.triggerHapticFeedback(context)
                                when {
                                    isGenerating -> {
                                        chatViewModel.cancelGeneration()
                                        val lastUserMsg = messages.lastOrNull { it.role == "user" }
                                        if (lastUserMsg != null) inputText = lastUserMsg.content
                                    }
                                    isDictating -> startVoiceAssistant()
                                    inputText.isNotBlank() || pendingImagePath != null -> {
                                        chatViewModel.submitPrompt(inputText)
                                        inputText = ""
                                    }
                                    else -> {
                                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                            context,
                                            android.Manifest.permission.RECORD_AUDIO
                                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            startVoiceAssistant()
                                        } else {
                                            recordAudioPermissionLauncher.launch(
                                                android.Manifest.permission.RECORD_AUDIO
                                            )
                                        }
                                    }
                                }
                            },
                            enabled = actionActive,
                            modifier = Modifier.size(44.dp),
                            backgroundColor = when {
                                isGenerating || isDictating -> DaexTheme.colors.primary
                                !isModelReady -> DaexTheme.colors.primary.copy(alpha = 0.14f)
                                else -> DaexTheme.colors.primary
                            },
                            useDefaultPadding = false,
                            shape = CircleShape
                        ) {
                            when {
                                isGenerating || voiceState == VoiceState.LISTENING ->
                                    DaexStopIcon(color = DaexTheme.colors.onPrimary, modifier = Modifier.size(16.dp))
                                voiceState == VoiceState.PROCESSING -> DaexLoader(size = 24.dp)
                                else -> Crossfade(
                                    targetState = inputText.isBlank() && pendingImagePath == null,
                                    label = "morph_button"
                                ) { empty ->
                                    val iconColor = if (!isModelReady) {
                                        DaexTheme.colors.primary.copy(alpha = 0.35f)
                                    } else {
                                        DaexTheme.colors.onPrimary
                                    }
                                    if (empty) {
                                        DaexMicIcon(color = iconColor, modifier = Modifier.size(18.dp))
                                    } else {
                                        DaexSendIcon(color = iconColor, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
                photoPickerLauncher.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    )
                )
            }
        )
    }
}

@Suppress("FunctionNaming")
@Composable
private fun EmptyChatHero(subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        DaexLogo(size = 80.dp, ambient = true)
        Spacer(modifier = Modifier.height(16.dp))
        BasicText(
            text = "Welcome to D A E X",
            style = DaexTheme.typography.h2.copy(
                color = DaexTheme.colors.onBackground,
                fontSize = 22.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                letterSpacing = 3.sp
            )
        )
        Spacer(modifier = Modifier.height(8.dp))
        BasicText(
            text = subtitle,
            style = DaexTheme.typography.body1.copy(
                color = DaexTheme.colors.onBackground.copy(alpha = 0.5f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 22.sp
            )
        )
    }
}