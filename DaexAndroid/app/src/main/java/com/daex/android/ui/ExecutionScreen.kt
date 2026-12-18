package com.daex.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.daex.android.ui.viewmodels.AudioSessionViewModel
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import com.daex.android.domain.ModelBank
import com.daex.android.data.ModelManager
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.domain.PermissionRequest
import com.daex.android.ui.viewmodels.VoiceState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.ui.draw.alpha
import com.daex.android.ui.components.*
import com.daex.android.framework.BackendType
import com.daex.android.framework.Message
import com.daex.android.ui.icarus.ICARUS_DOT_DP
import com.daex.android.ui.icarus.IcarusMood
import com.daex.android.ui.icarus.rememberIcarusArt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import com.daex.android.ui.theme.DaexTheme
import androidx.compose.ui.window.Popup
import androidx.compose.ui.unit.IntOffset
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.content.Context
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

@Composable
fun ExecutionScreen(
    chatViewModel: ChatViewModel,
    audioSessionViewModel: AudioSessionViewModel,
    ttsViewModel: TtsViewModel,
    settingsViewModel: SettingsViewModel,
    modelManager: ModelManager,
    onBack: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDesk: (() -> Unit)? = null
) {
    val messages by chatViewModel.messages.collectAsState()
    val activePermission by chatViewModel.activePermission.collectAsState()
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
    val uploadedFiles by chatViewModel.uploadedFiles.collectAsState()
    val attachedFiles by chatViewModel.attachedFiles.collectAsState()
    val downloadedModelIds by settingsViewModel.downloadedModelIds.collectAsState()
    var documentLibraryVisible by remember { mutableStateOf(false) }
    var savedPromptLibraryVisible by remember { mutableStateOf(false) }
    val pinnedMessages by chatViewModel.pinnedMessages.collectAsState()
    val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
    val voiceState by audioSessionViewModel.voiceState.collectAsState()
    val voiceAmplitude by audioSessionViewModel.voiceAmplitude.collectAsState()
    val selectedBackend by settingsViewModel.selectedBackend.collectAsState()
    val suggestedPrompts by chatViewModel.suggestedPrompts.collectAsState()
    val isVoiceSessionActive by audioSessionViewModel.isLiveVoiceActive.collectAsState()
    val isTtsEnabled by ttsViewModel.isTtsEnabled.collectAsState()
    val isTtsDownloaded by ttsViewModel.isTtsDownloaded.collectAsState()
    val speakingMessageId by ttsViewModel.speakingMessageId.collectAsState()
    
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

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

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            settingsViewModel.triggerHapticFeedback(context)
            audioSessionViewModel.startLiveVoiceSession { recognizedText ->
                inputText = recognizedText
            }
        } else {
            android.widget.Toast.makeText(context, "Microphone permission is required for voice mode.", android.widget.Toast.LENGTH_LONG).show()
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

    var sidebarVisible by remember { mutableStateOf(false) }
    var selectorVisible by remember { mutableStateOf(false) }
    var backendMenuExpanded by remember { mutableStateOf(false) }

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

    LaunchedEffect(messages.size, isGenerating, lastMessageContent) {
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = 1f - liveOverlayAlpha }
                    .padding(top = 16.dp, start = 16.dp, end = 16.dp, bottom = 12.dp)
            ) {
                BasicText(
                    text = "☰",
                    style = DaexTheme.typography.h2.copy(color = DaexTheme.colors.primary),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clickable {
                            settingsViewModel.triggerHapticFeedback(context)
                            sidebarVisible = true
                        }
                        .padding(8.dp)
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clickable {
                            if (!isGenerating && !isReflecting && !isVectorizing) {
                                settingsViewModel.triggerHapticFeedback(context)
                                selectorVisible = true
                            }
                        }
                ) {
                    BasicText(
                        text = "DAEX", 
                        style = DaexTheme.typography.h1.copy(
                            color = DaexTheme.colors.onBackground,
                            fontSize = 16.sp,
                            letterSpacing = 2.sp
                        )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            text = currentModel?.name ?: "select engine",
                            style = DaexTheme.typography.mono.copy(
                                color = DaexTheme.colors.primary.copy(alpha = if (currentModel != null) 0.6f else 0.4f),
                                fontSize = 8.sp
                            )
                        )
                        val canChangeModel = !isGenerating && !isReflecting && !isVectorizing
                        if (canChangeModel) {
                            Spacer(modifier = Modifier.width(4.dp))
                            BasicText(
                                text = "▾",
                                style = DaexTheme.typography.mono.copy(
                                    color = DaexTheme.colors.primary.copy(alpha = if (currentModel != null) 0.6f else 0.4f),
                                    fontSize = 8.sp
                                )
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(DaexTheme.colors.primary.copy(alpha = 0.08f))
                            .border(0.5.dp, DaexTheme.colors.primary.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                            .clickable { 
                                if (modelStatus == ModelStatus.READY && !isGenerating && !isReflecting && !isVectorizing) {
                                    backendMenuExpanded = true 
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        val showBadgeDropdown = modelStatus == ModelStatus.READY && !isGenerating && !isReflecting && !isVectorizing
                        BasicText(
                            text = statusBadgeText + if (showBadgeDropdown) " ▾" else "",
                            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.onSurface, fontSize = 10.sp)
                        )
                    }

                    if (backendMenuExpanded) {
                        Popup(
                            alignment = Alignment.TopEnd,
                            offset = IntOffset(x = 0, y = 110),
                            onDismissRequest = { backendMenuExpanded = false }
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(170.dp)
                                    .height(IntrinsicSize.Min)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .graphicsLayer {
                                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                                renderEffect = android.graphics.RenderEffect
                                                    .createBlurEffect(15f, 15f, android.graphics.Shader.TileMode.DECAL)
                                                    .asComposeRenderEffect()
                                            }
                                        }
                                        .background(DaexTheme.colors.surface.copy(alpha = 0.85f))
                                        .border(0.5.dp, DaexTheme.colors.primary.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                )

                                Column(modifier = Modifier.fillMaxWidth().padding(6.dp)) {
                                    if (currentModel == null || currentModel!!.supportedBackends.contains(BackendType.CPU)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    backendMenuExpanded = false
                                                    settingsViewModel.setBackend(BackendType.CPU)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (selectedBackend == BackendType.CPU) DaexTheme.colors.primary else Color.Transparent))
                                            Spacer(modifier = Modifier.width(10.dp))
                                            BasicText(text = "CPU", style = DaexTheme.typography.body2.copy(color = if (selectedBackend == BackendType.CPU) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = if (selectedBackend == BackendType.CPU) FontWeight.Bold else FontWeight.Normal))
                                        }
                                    }
                                    if (currentModel == null || currentModel!!.supportedBackends.contains(BackendType.GPU)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    backendMenuExpanded = false
                                                    settingsViewModel.setBackend(BackendType.GPU)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (selectedBackend == BackendType.GPU) DaexTheme.colors.primary else Color.Transparent))
                                            Spacer(modifier = Modifier.width(10.dp))
                                            BasicText(text = "GPU offload", style = DaexTheme.typography.body2.copy(color = if (selectedBackend == BackendType.GPU) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = if (selectedBackend == BackendType.GPU) FontWeight.Bold else FontWeight.Normal))
                                        }
                                    }
                                    if (currentModel == null || currentModel!!.supportedBackends.contains(BackendType.NPU)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    backendMenuExpanded = false
                                                    settingsViewModel.setBackend(BackendType.NPU)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (selectedBackend == BackendType.NPU) DaexTheme.colors.primary else Color.Transparent))
                                            Spacer(modifier = Modifier.width(10.dp))
                                            BasicText(text = "NPU acceleration", style = DaexTheme.typography.body2.copy(color = if (selectedBackend == BackendType.NPU) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = if (selectedBackend == BackendType.NPU) FontWeight.Bold else FontWeight.Normal))
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                            Box(modifier = Modifier.fillMaxWidth().clickable { (currentModel ?: selectedModel).let { settingsViewModel.loadModel(it) } }, contentAlignment = Alignment.Center) {
                                BasicText(text = "engine not loaded, tap to load", style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp))
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - liveOverlayAlpha }) {
                    if (messages.isEmpty()) {
                        SuggestedPrompts(
                            prompts = suggestedPrompts,
                            onSelectPrompt = {
                                settingsViewModel.triggerHapticFeedback(context)
                                if (isModelReady && !isGenerating) {
                                    chatViewModel.submitPrompt(it)
                                } else if (!isModelReady) {
                                    (currentModel ?: selectedModel).let { model -> settingsViewModel.loadModel(model) }
                                }
                            }
                        )
                    } else {
                        val visibleMessages = messages.filter { !it.content.startsWith(COMPACTION_PREFIX) }
                        val lastModelId = visibleMessages.lastOrNull { it.role == "model" }?.id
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
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 120.dp, top = 16.dp)
                        ) {
                            items(rows) { group ->
                                val msg = group.first()
                                if (msg.role == "system") {
                                    WorkLines(group)
                                    return@items
                                }
                                val isLastModel = msg.id == lastModelId
                                MessageLine(
                                    message = msg,
                                    isLastModel = isLastModel,
                                    isGenerating = isGenerating,
                                    tokenSpeed = tokenSpeed,
                                    activePermission = if (isLastModel) activePermission else null,
                                    isSpeaking = msg.id == speakingMessageId,
                                    onSpeak = if (isVoiceSessionActive || msg.role != "model") null else {
                                        { ttsViewModel.speakMessage(msg, isVoiceSessionActive) }
                                    },
                                    onTogglePin = if (msg.role == "user" || msg.role == "model") {
                                        { chatViewModel.togglePin(msg) }
                                    } else null
                                )
                            }
                            item { Spacer(modifier = Modifier.height(1.dp).fillMaxWidth()) }
                        }
                    }
                }

                Box(modifier = Modifier.align(Alignment.Center).offset(y = (-80).dp)) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isVoiceSessionActive,
                        enter = fadeIn(animationSpec = tween(500)),
                        exit  = fadeOut(animationSpec = tween(350))
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            // DIIZZY: Replaced Crossfade with the Ephemeral Telemetry Ticker
                            val telemetryState = when (voiceState) {
                                VoiceState.SPEAKING   -> "speaking"
                                VoiceState.PROCESSING -> "thinking"
                                VoiceState.LISTENING  -> "listening"
                                else                  -> "starting"
                            }
                            
                            TelemetryTicker(systemState = telemetryState)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isReasoningEnabled) DaexTheme.colors.primary.copy(alpha=0.15f) else DaexTheme.colors.onSurface.copy(alpha=0.1f))
                                .border(0.5.dp, if (isReasoningEnabled) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha=0.2f), RoundedCornerShape(16.dp))
                                .clickable {
                                    settingsViewModel.triggerHapticFeedback(context)
                                    settingsViewModel.toggleReasoning()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (isReasoningEnabled) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha=0.4f)))
                                Spacer(modifier = Modifier.width(6.dp))
                                BasicText(text = if (isReasoningEnabled) "reasoning" else "fast", style = DaexTheme.typography.mono.copy(color = if (isReasoningEnabled) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha=0.6f), fontSize = 10.sp))
                            }
                        }
                    }

                    if (attachedFiles.isNotEmpty()) {
                        LazyRow(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(attachedFiles.size) { index ->
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(DaexTheme.colors.primary.copy(alpha = 0.12f)).border(0.5.dp, DaexTheme.colors.primary.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    BasicText(text = attachedFiles[index], style = DaexTheme.typography.caption.copy(color = DaexTheme.colors.primary))
                                }
                            }
                        }
                    }
 
                    if (isVectorizing) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = DaexTheme.colors.warning, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            BasicText(text = "indexing file", style = DaexTheme.typography.caption.copy(color = DaexTheme.colors.warning))
                        }
                    }
 
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
                        val maxBarWidth = maxWidth
                        
                        // DIIZZY: Stateful visual tracking to avoid coroutine/allocation overhead during active drag
                        var isDragging by remember { mutableStateOf(false) }
                        var rawDragOffset by remember { mutableFloatStateOf(0f) }
                        val dragOffset = remember { Animatable(0f) }
                        val maxDragDistancePx = with(LocalDensity.current) { 150.dp.toPx() }

                        val currentOffset = if (isDragging) rawDragOffset else dragOffset.value

                        val currentIsVoiceSessionActive by rememberUpdatedState(isVoiceSessionActive)
                        val currentIsGenerating by rememberUpdatedState(isGenerating)
                        val currentIsModelReady by rememberUpdatedState(isModelReady)
                        val currentIsTtsEnabled by rememberUpdatedState(isTtsEnabled)
                        val currentIsTtsDownloaded by rememberUpdatedState(isTtsDownloaded)

                        LaunchedEffect(isVoiceSessionActive) {
                            if (!isVoiceSessionActive) {
                                dragOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                rawDragOffset = 0f
                            }
                        }

                        val dragProgress = if (maxDragDistancePx > 0f) {
                            (kotlin.math.abs(currentOffset) / maxDragDistancePx).coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        val transitionProgress by animateFloatAsState(
                            targetValue = if (isVoiceSessionActive) 1f else 0f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "transition_progress"
                        )

                        val dragShrunkWidth = maxBarWidth + with(LocalDensity.current) { currentOffset.toDp() }
                        val barWidth = dragShrunkWidth + (120.dp - dragShrunkWidth) * transitionProgress

                        Box(
                            modifier = Modifier
                                .width(barWidth)
                                .heightIn(min = 52.dp, max = 200.dp)
                                .align(Alignment.Center)
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            if (!currentIsVoiceSessionActive && currentIsModelReady && !currentIsGenerating && (!currentIsTtsEnabled || currentIsTtsDownloaded)) {
                                                isDragging = true
                                                rawDragOffset = dragOffset.value
                                            }
                                        },
                                        onDragCancel = {
                                            if (isDragging) {
                                                isDragging = false
                                                coroutineScope.launch {
                                                    dragOffset.snapTo(rawDragOffset)
                                                    dragOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            if (isDragging) {
                                                isDragging = false
                                                coroutineScope.launch {
                                                    dragOffset.snapTo(rawDragOffset)
                                                    if (rawDragOffset < -maxDragDistancePx * 0.6f && currentIsModelReady && !currentIsGenerating && (!currentIsTtsEnabled || currentIsTtsDownloaded)) {
                                                        dragOffset.animateTo(-maxDragDistancePx, tween(200))
                                                        val permissionCheck = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
                                                        if (permissionCheck == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                                            settingsViewModel.triggerHapticFeedback(context)
                                                            audioSessionViewModel.startLiveVoiceSession { recognizedText -> inputText = recognizedText }
                                                        } else {
                                                            recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                                            dragOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                                        }
                                                    } else {
                                                        dragOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                                    }
                                                }
                                            }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            if (currentIsVoiceSessionActive) {
                                                if (dragAmount > 10f) {
                                                    change.consume()
                                                    settingsViewModel.triggerHapticFeedback(context)
                                                    audioSessionViewModel.stopLiveVoiceSession()
                                                }
                                            } else {
                                                if (isDragging && currentIsModelReady && !currentIsGenerating && (!currentIsTtsEnabled || currentIsTtsDownloaded)) {
                                                    change.consume()
                                                    rawDragOffset = (rawDragOffset + dragAmount).coerceIn(-maxDragDistancePx, 0f)
                                                    // DIIZZY: Trigger immediately on pull when crossing 95% threshold
                                                    if (rawDragOffset <= -maxDragDistancePx * 0.95f) {
                                                        isDragging = false
                                                        coroutineScope.launch {
                                                            dragOffset.snapTo(rawDragOffset)
                                                            dragOffset.animateTo(-maxDragDistancePx, tween(150))
                                                            val permissionCheck = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
                                                            if (permissionCheck == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                                                settingsViewModel.triggerHapticFeedback(context)
                                                                audioSessionViewModel.startLiveVoiceSession { recognizedText -> inputText = recognizedText }
                                                            } else {
                                                                recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                                                dragOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(RoundedCornerShape(28.dp))
                                    .graphicsLayer {
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                            renderEffect = android.graphics.RenderEffect.createBlurEffect(20f, 20f, android.graphics.Shader.TileMode.DECAL).asComposeRenderEffect()
                                        }
                                    }
                                    .background(DaexTheme.colors.background.copy(alpha = 0.85f))
                                    .drawBehind {
                                        // Draw drag progress glow
                                        if (dragProgress > 0f) {
                                            val glowColor = auraColor.copy(alpha = dragProgress * 0.25f)
                                            drawRoundRect(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(glowColor, Color.Transparent),
                                                    center = Offset(size.width * (1f - dragProgress), size.height / 2f),
                                                    radius = size.width * 0.5f
                                                ),
                                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx(), 28.dp.toPx())
                                            )
                                        }

                                        val waveAlpha = if (isVoiceSessionActive) 1f else voiceModeProgress
                                        if (waveAlpha > 0f) {
                                            val activeAmplitude = if (isVoiceSessionActive && (voiceState == VoiceState.PROCESSING || isGenerating)) {
                                                0.15f + 0.1f * kotlin.math.sin(wavePhase * 2.0f)
                                            } else {
                                                smoothedAmplitude
                                            }
                                            drawVoiceWaveform(
                                                phase = wavePhase,
                                                amplitude = activeAmplitude,
                                                color = auraColor,
                                                alpha = waveAlpha
                                            )
                                        }
                                    }
                                    .border(
                                        width = if (isVoiceSessionActive) 1.dp else (0.5.dp + (1.dp * dragProgress).coerceAtMost(1.dp)),
                                        color = if (isVoiceSessionActive) {
                                            auraColor.copy(alpha = 0.6f)
                                        } else {
                                            lerp(
                                                DaexTheme.colors.onSurface.copy(alpha = 0.15f),
                                                auraColor.copy(alpha = 0.6f),
                                                dragProgress
                                            )
                                        },
                                        shape = RoundedCornerShape(28.dp)
                                    )
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val textFieldWeight = (1f - transitionProgress).coerceAtLeast(0.001f)

                                Row(
                                    modifier = Modifier
                                        .weight(textFieldWeight)
                                        // DIIZZY: Layout freeze to prevent text squishing on compress
                                        .requiredWidth(maxBarWidth - 64.dp)
                                        .graphicsLayer {
                                            alpha = (1f - transitionProgress).coerceIn(0f, 1f)
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DaexButton(
                                        onClick = { settingsViewModel.triggerHapticFeedback(context); documentLibraryVisible = true },
                                        enabled = !isGenerating && !isVectorizing && isModelReady && transitionProgress < 0.5f,
                                        modifier = Modifier.size(36.dp),
                                        backgroundColor = Color.Transparent,
                                        useDefaultPadding = false,
                                        shape = CircleShape
                                    ) {
                                        BasicText(text = "+", style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.primary, fontSize = 18.sp))
                                    }
                                    val placeholderText = when {
                                        !isModelReady -> "engine not loaded"
                                        voiceState == VoiceState.LISTENING -> "listening"
                                        voiceState == VoiceState.PROCESSING -> "transcribing"
                                        isTtsEnabled && !isTtsDownloaded -> "download the voice engine in settings first"
                                        else -> "ask ICARUS"
                                    }
                                    DaexTextField(
                                        value = inputText,
                                        onValueChange = { inputText = it },
                                        modifier = Modifier.weight(1f),
                                        placeholder = placeholderText,
                                        enabled = !isGenerating && isModelReady && voiceState != VoiceState.LISTENING && transitionProgress < 0.5f,
                                        backgroundColor = Color.Transparent,
                                        minLines = 1,
                                        maxLines = 6
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp * (1f - transitionProgress)))

                                Box(
                                    modifier = Modifier
                                        .graphicsLayer {
                                            alpha = (1f - transitionProgress).coerceIn(0f, 1f)
                                            // DIIZZY: Subtle visual shift for gesture pull feeling
                                            translationX = -dragProgress * 12.dp.toPx()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    DaexButton(
                                        onClick = {
                                            if (isGenerating) {
                                                settingsViewModel.triggerHapticFeedback(context)
                                                chatViewModel.cancelGeneration()
                                                val lastUserMsg = messages.lastOrNull { it.role == "user" }
                                                if (lastUserMsg != null) inputText = lastUserMsg.content
                                            } else if (inputText.isNotEmpty()) {
                                                settingsViewModel.triggerHapticFeedback(context)
                                                chatViewModel.submitPrompt(inputText)
                                                inputText = ""
                                            } else if (!isTtsEnabled || isTtsDownloaded) {
                                                settingsViewModel.triggerHapticFeedback(context)
                                                val permissionCheck = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
                                                if (permissionCheck == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                                    audioSessionViewModel.startLiveVoiceSession { recognizedText -> inputText = recognizedText }
                                                } else {
                                                    recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                                }
                                            } else {
                                                settingsViewModel.triggerHapticFeedback(context)
                                                android.widget.Toast.makeText(context, "TTS voice engine is not downloaded yet. Please download it in Settings.", android.widget.Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        enabled = (isGenerating || isModelReady) && (isGenerating || inputText.isNotEmpty() || (!isVoiceSessionActive && voiceState != VoiceState.PROCESSING)) && transitionProgress < 0.5f,
                                        modifier = Modifier.size(44.dp),
                                        backgroundColor = if (isVoiceSessionActive) Color.Transparent else if (isGenerating) DaexTheme.colors.primary else if (!isModelReady) DaexTheme.colors.primary.copy(alpha = 0.1f) else DaexTheme.colors.primary,
                                        useDefaultPadding = false,
                                        shape = CircleShape
                                    ) {
                                        if (isGenerating) {
                                            DaexStopIcon(color = DaexTheme.colors.onPrimary, modifier = Modifier.size(16.dp))
                                        } else if (voiceState == VoiceState.PROCESSING) {
                                            DaexLoader(size = 28.dp)
                                        } else {
                                            Crossfade(targetState = inputText.isEmpty(), label = "morph_button") { isEmpty ->
                                                if (isEmpty) {
                                                    val micBlocked = !isModelReady || (isTtsEnabled && !isTtsDownloaded)
                                                    DaexMicIcon(color = if (isVoiceSessionActive) DaexTheme.colors.primary else if (micBlocked) DaexTheme.colors.primary.copy(alpha = 0.3f) else DaexTheme.colors.onPrimary, modifier = Modifier.size(18.dp))
                                                } else {
                                                    DaexSendIcon(color = if (!isModelReady) DaexTheme.colors.primary.copy(alpha = 0.3f) else DaexTheme.colors.onPrimary, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        var memoryEditorVisible by remember { mutableStateOf(false) }

        ModelSelectorModal(
            visible = selectorVisible,
            onClose = { selectorVisible = false },
            onSelect = { 
                settingsViewModel.triggerHapticFeedback(context)
                selectedModel = it
                selectorVisible = false
                settingsViewModel.loadModel(it)
            },
            onOpenMarketplace = { selectorVisible = false; onOpenGallery() },
            downloadedModelIds = downloadedModelIds,
            onDelete = { settingsViewModel.deleteModel(it) },
            onOpenDesk = onOpenDesk?.let { open -> { selectorVisible = false; open() } },
            onUseDesktopModel = {
                settingsViewModel.triggerHapticFeedback(context)
                selectedModel = com.daex.android.domain.ModelBank.deskModel
                selectorVisible = false
                settingsViewModel.loadModel(com.daex.android.domain.ModelBank.deskModel)
            }
        )

        Sidebar(
            visible = sidebarVisible,
            onClose = { sidebarVisible = false },
            onNewConversation = { sidebarVisible = false; chatViewModel.clearMessages() },
            onOpenSettings = { sidebarVisible = false; onOpenSettings() },
            onOpenGallery = onOpenGallery,
            onOpenSavedPrompts = {
                chatViewModel.refreshPinnedMessages()
                savedPromptLibraryVisible = true
            },
            chatViewModel = chatViewModel
        )

        SavedPromptLibraryModal(
            visible = savedPromptLibraryVisible,
            onClose = { savedPromptLibraryVisible = false },
            pinnedMessages = pinnedMessages,
            onUsePrompt = { msg ->
                savedPromptLibraryVisible = false
                settingsViewModel.triggerHapticFeedback(context)
                if (isModelReady && !isGenerating) {
                    chatViewModel.clearMessages()
                    chatViewModel.submitPrompt(msg.content)
                } else if (!isModelReady) {
                    (currentModel ?: selectedModel).let { model -> settingsViewModel.loadModel(model) }
                }
            },
            onUnpin = { msg -> chatViewModel.togglePin(msg) }
        )

        MemoryEditorModal(
            visible = memoryEditorVisible,
            onClose = { memoryEditorVisible = false },
            initialContent = chatViewModel.coreMemoryText.collectAsState().value,
            onSave = { chatViewModel.saveCoreMemory(it); memoryEditorVisible = false }
        )

        DocumentLibraryModal(
            visible = documentLibraryVisible,
            onClose = { documentLibraryVisible = false },
            uploadedFiles = uploadedFiles,
            attachedFiles = attachedFiles,
            onToggleAttachment = { chatViewModel.toggleAttachedFile(it) },
            onDeleteFromLibrary = { chatViewModel.deleteUploadedFile(it) },
            onUploadNew = { filePickerLauncher.launch("*/*") }
        )
    }
}