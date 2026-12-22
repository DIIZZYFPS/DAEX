package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.data.ModelManager
import com.daex.android.ui.components.AmbientAura
import com.daex.android.ui.components.DaexLogo
import com.daex.android.ui.components.GlyphButton
import com.daex.android.ui.icarus.ICARUS_DOT_DP
import com.daex.android.ui.icarus.IcarusMood
import com.daex.android.ui.icarus.rememberIcarusArt
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.OnboardingViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import kotlinx.coroutines.launch

private const val TOUR_PAGES = 3
private const val WELCOME_SPACING_MS = 1400
private const val PULSE_MS = 1100
private const val ICARUS_ALPHA_MS = 700
private const val ICARUS_ALPHA_WELCOME = 0.55f
private const val ICARUS_ALPHA_SETUP = 0.24f
private const val TITLE_LETTER_SPACING = 14f
private const val AURA_BASE = 0.22f
private const val AURA_SPAN = 0.78f

@Suppress("FunctionNaming", "LongParameterList")
@Composable
fun LandingScreen(
    onContinue: () -> Unit,
    onUseDesktop: () -> Unit = onContinue,
    onboardingViewModel: OnboardingViewModel,
    settingsViewModel: SettingsViewModel,
    modelManager: ModelManager,
    isReplay: Boolean = false
) {
    val pagerState = rememberPagerState(pageCount = { TOUR_PAGES })
    val scope = rememberCoroutineScope()
    val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
    val modelStatus by settingsViewModel.modelStatus.collectAsState()
    val isWorking = modelStatus == ModelStatus.DOWNLOADING || modelStatus == ModelStatus.LOADING

    BackHandler(enabled = pagerState.currentPage > 0) {
        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
    }

    val auraIntensity = if (isAuraEnabled) {
        val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction) / (TOUR_PAGES - 1).toFloat()
        (AURA_BASE + AURA_SPAN * progress).coerceIn(0f, 1f)
    } else {
        0f
    }
    val auraColor = if (isWorking) DaexTheme.colors.warning else DaexTheme.colors.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DaexTheme.colors.background)
            .landingIcarus(isAuraEnabled, working = isWorking, prominent = pagerState.currentPage == 0)
    ) {
        AmbientAura(intensity = auraIntensity, color = auraColor)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            LandingTopBar(
                canGoBack = pagerState.currentPage > 0,
                isReplay = isReplay,
                onBack = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
                onSkip = onContinue
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> WelcomeSlide { scope.launch { pagerState.animateScrollToPage(1) } }
                    1 -> EngineSetupSlide(
                        settingsViewModel = settingsViewModel,
                        modelManager = modelManager,
                        isReplay = isReplay,
                        onEngineChosen = { scope.launch { pagerState.animateScrollToPage(2) } },
                        onUseDesktop = onUseDesktop
                    )
                    else -> ReadyShowcaseSlide(
                        settingsViewModel = settingsViewModel,
                        onboardingViewModel = onboardingViewModel,
                        isReplay = isReplay,
                        onContinue = onContinue
                    )
                }
            }
            LandingDots(currentPage = pagerState.currentPage)
        }
    }
}

@Composable
private fun Modifier.landingIcarus(enabled: Boolean, working: Boolean, prominent: Boolean): Modifier {
    val icarus = rememberIcarusArt(running = enabled)
    SideEffect { icarus?.mood = IcarusMood(working = working, burn = 0f, voice = false) }
    val alpha by animateFloatAsState(
        targetValue = if (prominent) ICARUS_ALPHA_WELCOME else ICARUS_ALPHA_SETUP,
        animationSpec = tween(durationMillis = ICARUS_ALPHA_MS, easing = FastOutSlowInEasing),
        label = "landing_icarus_alpha"
    )
    val ramp = DaexTheme.colors.ramp
    val burn = DaexTheme.colors.burn
    return drawBehind {
        if (enabled && icarus != null) {
            icarus.frame.longValue
            icarus.draw(this, ramp, burn, alpha, ICARUS_DOT_DP.dp.toPx())
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun LandingTopBar(
    canGoBack: Boolean,
    isReplay: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit
) {
    val tones = DaexTheme.colors.tones
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (canGoBack) {
            GlyphButton("←", "previous step", onBack)
        } else {
            Spacer(Modifier.size(48.dp))
        }
        if (isReplay) {
            BasicText(
                text = "skip",
                style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSkip)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun LandingDots(currentPage: Int) {
    val colors = DaexTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(TOUR_PAGES) { index ->
            val selected = currentPage == index
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(if (selected) 7.dp else 5.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.primary else colors.tones.faint)
            )
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun WelcomeSlide(onNext: () -> Unit) {
    val colors = DaexTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val spacing by animateFloatAsState(
        targetValue = if (expanded) TITLE_LETTER_SPACING else 0f,
        animationSpec = tween(durationMillis = WELCOME_SPACING_MS, easing = FastOutSlowInEasing),
        label = "logo_spacing"
    )
    LaunchedEffect(Unit) { expanded = true }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        DaexLogo(size = 116.dp, ambient = true)
        Spacer(Modifier.height(28.dp))
        BasicText(
            text = "DAEX",
            style = DaexTheme.typography.h1.copy(
                color = colors.primary,
                fontSize = 42.sp,
                letterSpacing = spacing.sp
            )
        )
        BasicText(
            text = "daedalus execution engine",
            style = DaexTheme.typography.mono.copy(color = colors.tones.soft, fontSize = 11.sp),
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(18.dp))
        BasicText(
            text = "runs privately on this phone, or on your desktop over Tailscale.",
            style = DaexTheme.typography.body2.copy(
                color = colors.tones.dim,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )
        )
        Spacer(Modifier.height(44.dp))
        EntryArrowButton(onNext)
    }
}

@Suppress("FunctionNaming")
@Composable
private fun EntryArrowButton(onNext: () -> Unit) {
    val colors = DaexTheme.colors
    val pulse = rememberInfiniteTransition(label = "entry_pulse")
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS, easing = LinearEasing), RepeatMode.Reverse),
        label = "ring_alpha"
    )
    Box(
        modifier = Modifier
            .size(62.dp)
            .clip(CircleShape)
            .background(colors.primary.copy(alpha = 0.08f * ringAlpha))
            .border(1.dp, colors.primary.copy(alpha = 0.45f * ringAlpha), CircleShape)
            .clickable(role = Role.Button, onClick = onNext),
        contentAlignment = Alignment.Center
    ) {
        BasicText("→", style = DaexTheme.typography.h2.copy(color = colors.primary, fontSize = 24.sp))
    }
    Spacer(Modifier.height(10.dp))
    BasicText("get started", style = DaexTheme.typography.mono.copy(color = colors.tones.dim, fontSize = 10.sp))
}
