package com.daex.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.cards.ActionCard
import com.daex.android.ui.components.ActionCardView
import com.daex.android.ui.components.Choices
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.components.cardBackdrop
import com.daex.android.ui.components.drawVoiceWaveform
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.OnboardingViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import kotlinx.coroutines.launch

private const val PREVIEW_WAVE_MS = 2000
private const val LOADING_PULSE_MS = 1200
private const val FULL_PROGRESS = 100f
private const val MIN_PROGRESS_BAR = 0.04f
private const val WAVE_BASE_AMP = 0.25f
private const val WAVE_MOD_AMP = 0.14f
private const val WAVE_FREQ = 1.5f

private enum class ShowcaseTab(val label: String) {
    CARDS("cards"),
    VOICE("voice & docs"),
    DESK("phone + desk")
}

@Suppress("FunctionNaming")
@Composable
internal fun ReadyShowcaseSlide(
    settingsViewModel: SettingsViewModel,
    onboardingViewModel: OnboardingViewModel,
    isReplay: Boolean,
    onContinue: () -> Unit
) {
    val tones = DaexTheme.colors.tones
    val modelStatus by settingsViewModel.modelStatus.collectAsState()
    val downloadProgress by settingsViewModel.downloadProgress.collectAsState()
    val errorMessage by settingsViewModel.errorMessage.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(ShowcaseTab.CARDS) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BasicText("a quick look", style = DaexTheme.typography.h2.copy(color = tones.white, fontSize = 20.sp))
            EngineProgressBanner(modelStatus, downloadProgress, errorMessage)
            Choices(
                options = ShowcaseTab.entries.map { it to it.label },
                picked = tab,
                onPick = { tab = it },
                fill = true
            )
            AnimatedContent(targetState = tab, label = "showcase_tab") { shown ->
                when (shown) {
                    ShowcaseTab.CARDS -> CardsPreview()
                    ShowcaseTab.VOICE -> VoiceDocsPreview()
                    ShowcaseTab.DESK -> DeskSwitchPreview()
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        WordButton(
            text = if (isReplay) "done" else "open DAEX",
            modifier = Modifier.fillMaxWidth(),
            strong = true
        ) {
            scope.launch {
                if (!isReplay) onboardingViewModel.completeOnboarding()
                onContinue()
            }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun EngineProgressBanner(status: ModelStatus, progress: Int, errorMessage: String?) {
    val tones = DaexTheme.colors.tones
    val pulse = rememberInfiniteTransition(label = "load_bar")
    val pulseFraction by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(tween(LOADING_PULSE_MS, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse_fraction"
    )
    val label = engineBannerLabel(status, progress, errorMessage)
    val fill = when (status) {
        ModelStatus.DOWNLOADING -> (progress / FULL_PROGRESS).coerceIn(MIN_PROGRESS_BAR, 1f)
        ModelStatus.LOADING -> pulseFraction
        ModelStatus.READY -> 1f
        ModelStatus.ERROR, ModelStatus.NOT_DOWNLOADED -> 0f
    }
    val barColor = when (status) {
        ModelStatus.ERROR -> DaexTheme.colors.error
        ModelStatus.READY -> DaexTheme.colors.primary
        else -> DaexTheme.colors.warning
    }
    val textColor = if (status == ModelStatus.ERROR) DaexTheme.colors.error else tones.body
    Group {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LitDot(status == ModelStatus.READY)
                BasicText(label, style = DaexTheme.typography.mono.copy(color = textColor, fontSize = 12.sp))
            }
            if (fill > 0f) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(tones.faint)) {
                    Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(barColor))
                }
            }
        }
    }
}

private fun engineBannerLabel(status: ModelStatus, progress: Int, errorMessage: String?): String = when (status) {
    ModelStatus.DOWNLOADING -> "downloading engine · $progress%"
    ModelStatus.LOADING -> "loading engine onto this phone…"
    ModelStatus.READY -> "engine ready"
    ModelStatus.ERROR -> errorMessage ?: "engine failed to load"
    ModelStatus.NOT_DOWNLOADED -> "you can download an engine anytime in settings"
}

@Suppress("FunctionNaming")
@Composable
private fun CardsPreview() {
    val tones = DaexTheme.colors.tones
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(
            text = "Ask for a timer, ride, forecast, or directions — ICARUS drafts a card and waits for your tap.",
            style = DaexTheme.typography.body2.copy(color = tones.dim, fontSize = 13.sp, lineHeight = 19.sp)
        )
        val demoCard = remember {
            ActionCard(
                id = "tour_timer",
                kind = ActionCard.Kind.TIMER,
                title = "12 minutes",
                detail = "check the oven"
            )
        }
        ActionCardView(card = demoCard, isFresh = true, onAnswer = { _, _ -> })
    }
}

@Suppress("FunctionNaming")
@Composable
private fun VoiceDocsPreview() {
    val tones = DaexTheme.colors.tones
    val wave = rememberInfiniteTransition(label = "preview_wave")
    val phase by wave.animateFloat(
        initialValue = 0f,
        targetValue = 2f * kotlin.math.PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(PREVIEW_WAVE_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase"
    )
    val accent = DaexTheme.colors.primary
    Column(
        modifier = Modifier.fillMaxWidth().cardBackdrop().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BasicText(
            text = "Tap the mic to dictate while keeping your chat in view. " +
                "Attach PDFs or text files with + to search them offline.",
            style = DaexTheme.typography.body2.copy(color = tones.body, fontSize = 13.sp, lineHeight = 19.sp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(DaexTheme.colors.background.copy(alpha = 0.6f))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(23.dp))
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val amp = WAVE_BASE_AMP + WAVE_MOD_AMP * kotlin.math.sin(phase * WAVE_FREQ)
                drawVoiceWaveform(phase = phase, amplitude = amp, color = accent, alpha = 0.9f)
            }
            BasicText(
                text = "listening… tap stop to send",
                style = DaexTheme.typography.body2.copy(color = tones.soft, fontSize = 12.sp),
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp)
            )
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun DeskSwitchPreview() {
    val tones = DaexTheme.colors.tones
    Column(
        modifier = Modifier.fillMaxWidth().cardBackdrop().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText("phone", style = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 12.sp))
            BasicText("⇄", style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.primary, fontSize = 13.sp))
            BasicText("desk", style = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 12.sp))
        }
        BasicText(
            text = "Swipe or tap the top bar to switch between local ICARUS on this phone " +
                "and your desktop over Tailscale. Desktops on the same Wi-Fi show up automatically.",
            style = DaexTheme.typography.body2.copy(color = tones.body, fontSize = 13.sp, lineHeight = 19.sp)
        )
        BasicText(
            text = "memory, chats, and documents stay on your own devices.",
            style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 11.sp, textAlign = TextAlign.Start)
        )
    }
}
