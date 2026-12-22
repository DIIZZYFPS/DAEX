package com.daex.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.domain.Model
import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard
import com.daex.android.ui.components.COMPACTION_PREFIX
import com.daex.android.ui.components.DaexButton
import com.daex.android.ui.components.DaexLoader
import com.daex.android.ui.components.DaexLogo
import com.daex.android.ui.components.DaexMicIcon
import com.daex.android.ui.components.DaexSendIcon
import com.daex.android.ui.components.DaexStopIcon
import com.daex.android.ui.components.DaexTextField
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.MessageLine
import com.daex.android.ui.components.WorkLines
import com.daex.android.ui.components.drawVoiceWaveform
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.VoiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "MagicNumber")
@Composable
internal fun EngineStatusBanner(
    modelStatus: ModelStatus,
    downloadProgress: Int,
    errorMessage: String?,
    wantedModel: Model,
    isMissingLocally: Boolean,
    onRetry: () -> Unit,
    onLoad: () -> Unit,
    onOpenGallery: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(DaexTheme.colors.warning.copy(alpha = 0.08f))
            .border(width = 0.5.dp, color = DaexTheme.colors.warning.copy(alpha = 0.2f))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        when (modelStatus) {
            ModelStatus.DOWNLOADING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DaexLoader(size = 16.dp)
                    BasicText(
                        text = "downloading model, $downloadProgress%",
                        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(DaexTheme.colors.warning.copy(alpha = 0.15f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(downloadProgress / 100f)
                            .fillMaxHeight()
                            .background(DaexTheme.colors.warning)
                    )
                }
            }
            ModelStatus.LOADING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DaexLoader(size = 16.dp)
                    BasicText(
                        text = "loading the engine",
                        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp)
                    )
                }
            }
            ModelStatus.ERROR -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = errorMessage ?: "model error",
                        modifier = Modifier.weight(1f),
                        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.error, fontSize = 12.sp)
                    )
                    BasicText(
                        text = "retry",
                        modifier = Modifier.clickable(onClick = onRetry),
                        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.primary, fontSize = 12.sp)
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { if (isMissingLocally) onOpenGallery() else onLoad() },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = if (isMissingLocally) {
                            "${wantedModel.shortName} isn't on this phone, tap to get an engine"
                        } else {
                            "engine not loaded, tap to load"
                        },
                        style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp)
                    )
                }
            }
        }
    }
}

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod", "MagicNumber")
@Composable
internal fun PhoneMessageList(
    messages: List<Message>,
    listState: LazyListState,
    isGenerating: Boolean,
    tokenSpeed: Double,
    speakingMessageId: String?,
    onOpenShown: (ActionCard) -> Unit,
    onAnswerCard: (Message, ActionCard, Boolean) -> Unit,
    onChooseCard: (Message, ActionCard) -> Unit,
    onSpeak: (Message) -> Unit,
    onTogglePin: (Message) -> Unit,
    onCopy: (String) -> Unit,
    onRetry: () -> Unit,
    onEditLast: () -> Unit
) {
    val visibleMessages = remember(messages) {
        messages.filter { !it.content.startsWith(COMPACTION_PREFIX) }
    }
    val lastModelId = visibleMessages.lastOrNull { it.role == "model" }?.id
    val lastUserId = visibleMessages.lastOrNull { it.role == "user" }?.id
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
    SelectionContainer {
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
                            onOpenShown(card)
                        } else {
                            onAnswerCard(msg, card, accept)
                        }
                    },
                    onChoose = { card -> onChooseCard(msg, card) },
                    isSpeaking = msg.id == speakingMessageId,
                    onSpeak = if (msg.role != "model") null else ({ onSpeak(msg) }),
                    onTogglePin = if (msg.role == "user" || msg.role == "model") {
                        { onTogglePin(msg) }
                    } else {
                        null
                    },
                    onCopy = if (msg.content.isNotBlank()) ({ onCopy(msg.content) }) else null,
                    onRetry = if (isLastModel && !isGenerating) onRetry else null,
                    onEdit = if (isLastUser && !isGenerating) onEditLast else null
                )
            }
            item { Spacer(modifier = Modifier.height(1.dp).fillMaxWidth()) }
        }
    }
}

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod", "MagicNumber")
@Composable
internal fun PhoneComposer(
    inputText: String,
    onInputChange: (String) -> Unit,
    pendingImagePath: String?,
    onClearPendingImage: () -> Unit,
    attachedFiles: List<String>,
    isVectorizing: Boolean,
    indexingProgress: Pair<Int, Int>?,
    isReasoningEnabled: Boolean,
    onToggleReasoning: () -> Unit,
    isGenerating: Boolean,
    isModelReady: Boolean,
    voiceState: VoiceState,
    voiceModeProgress: Float,
    smoothedAmplitude: Float,
    wavePhase: Float,
    auraColor: Color,
    onOpenAttachments: () -> Unit,
    onStopGenerating: () -> Unit,
    onSend: () -> Unit,
    onVoiceAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 14.dp, start = 16.dp, end = 16.dp)
    ) {
        ComposerMetaRow(
            pendingImagePath = pendingImagePath,
            onClearPendingImage = onClearPendingImage,
            attachedFiles = attachedFiles,
            isVectorizing = isVectorizing,
            indexingProgress = indexingProgress,
            isReasoningEnabled = isReasoningEnabled,
            onToggleReasoning = onToggleReasoning
        )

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
                    onClick = onOpenAttachments,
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
                    onValueChange = onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = placeholderText,
                    enabled = !isGenerating && isModelReady && !isDictating,
                    backgroundColor = Color.Transparent,
                    minLines = 1,
                    maxLines = 6
                )
                Spacer(modifier = Modifier.width(6.dp))
                DaexButton(
                    onClick = {
                        when {
                            isGenerating -> onStopGenerating()
                            isDictating -> onVoiceAction()
                            inputText.isNotBlank() || pendingImagePath != null -> onSend()
                            else -> onVoiceAction()
                        }
                    },
                    enabled = isGenerating || isDictating || isModelReady,
                    modifier = Modifier.size(44.dp),
                    backgroundColor = if (!isModelReady && !isGenerating && !isDictating) {
                        DaexTheme.colors.primary.copy(alpha = 0.14f)
                    } else {
                        DaexTheme.colors.primary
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

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "MagicNumber")
@Composable
private fun ComposerMetaRow(
    pendingImagePath: String?,
    onClearPendingImage: () -> Unit,
    attachedFiles: List<String>,
    isVectorizing: Boolean,
    indexingProgress: Pair<Int, Int>?,
    isReasoningEnabled: Boolean,
    onToggleReasoning: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (pendingImagePath != null) {
            val thumbBmp by produceState<Bitmap?>(initialValue = null, pendingImagePath) {
                value = withContext(Dispatchers.IO) {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    runCatching { BitmapFactory.decodeFile(pendingImagePath, opts) }.getOrNull()
                }
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(HAIRLINE_DP.dp, hairline(), RoundedCornerShape(10.dp))
                    .clickable(onClick = onClearPendingImage)
            ) {
                thumbBmp?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "remove attached image",
                        contentScale = ContentScale.Crop,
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
                DaexLoader(size = 14.dp)
                BasicText(
                    text = indexingProgress?.let { (c, t) -> "indexing $c/$t" } ?: "indexing file",
                    style = DaexTheme.typography.caption.copy(color = DaexTheme.colors.warning)
                )
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        ReasoningChip(isReasoningEnabled, onToggleReasoning)
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun ReasoningChip(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (enabled) {
                    DaexTheme.colors.primary.copy(alpha = 0.15f)
                } else {
                    DaexTheme.colors.onSurface.copy(alpha = 0.08f)
                }
            )
            .border(
                HAIRLINE_DP.dp,
                if (enabled) DaexTheme.colors.primary else hairline(),
                RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) {
                            DaexTheme.colors.primary
                        } else {
                            DaexTheme.colors.onSurface.copy(alpha = 0.4f)
                        }
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            BasicText(
                text = if (enabled) "reasoning" else "fast",
                style = DaexTheme.typography.mono.copy(
                    color = if (enabled) DaexTheme.colors.primary else DaexTheme.colors.tones.tool,
                    fontSize = 10.sp
                )
            )
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun EmptyChatHero(subtitle: String) {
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
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            )
        )
        Spacer(modifier = Modifier.height(8.dp))
        BasicText(
            text = subtitle,
            style = DaexTheme.typography.body1.copy(
                color = DaexTheme.colors.onBackground.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )
        )
    }
}
