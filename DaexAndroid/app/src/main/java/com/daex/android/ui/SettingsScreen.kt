package com.daex.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.SettingsViewModel
import com.daex.android.ui.viewmodels.TtsViewModel
import com.daex.android.domain.Model
import com.daex.android.domain.ModelBank
import com.daex.android.data.ModelManager
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.HapticType
import com.daex.android.framework.ToolRegistry
import com.daex.android.ui.components.ConfirmDialog
import com.daex.android.ui.components.DaexSwitch
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens

@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    ttsViewModel: TtsViewModel,
    chatViewModel: ChatViewModel,
    modelManager: ModelManager,
    onBack: () -> Unit,
    onOpenGallery: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    val context = LocalContext.current

    val modelStatus by settingsViewModel.modelStatus.collectAsState()
    val currentModel by settingsViewModel.currentModel.collectAsState()
    val selectedModel = currentModel ?: ModelBank.generativeModels.first()

    val useGPU by settingsViewModel.useGPU.collectAsState()
    val isDark by settingsViewModel.isDarkMode.collectAsState()
    val colorScheme by settingsViewModel.colorScheme.collectAsState()
    val isSpeculativeDecodingEnabled by settingsViewModel.isSpeculativeDecodingEnabled.collectAsState()
    val inferenceTemperature by settingsViewModel.inferenceTemperature.collectAsState()
    val inferenceTopK by settingsViewModel.inferenceTopK.collectAsState()
    val inferenceTopP by settingsViewModel.inferenceTopP.collectAsState()
    val customSystemPrompt by settingsViewModel.customSystemPrompt.collectAsState()
    val isToolCallingEnabled by settingsViewModel.isToolCallingEnabled.collectAsState()
    val disabledToolIds by settingsViewModel.disabledToolIds.collectAsState()
    val uploadedFiles by chatViewModel.uploadedFiles.collectAsState()
    val downloadProgress by settingsViewModel.downloadProgress.collectAsState()
    val maxTokens by settingsViewModel.maxTokens.collectAsState()
    val isHapticEnabled by settingsViewModel.isHapticEnabled.collectAsState()
    val isAuraEnabled by settingsViewModel.isAuraEnabled.collectAsState()
    val isTtsEnabled by ttsViewModel.isTtsEnabled.collectAsState()
    val ttsVoiceId by ttsViewModel.ttsVoiceId.collectAsState()
    val isTtsDownloaded by ttsViewModel.isTtsDownloaded.collectAsState()
    val isTtsDownloading by ttsViewModel.isTtsDownloading.collectAsState()
    val ttsDownloadProgress by ttsViewModel.ttsDownloadProgress.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("tuning", "theme", "system")

    var memoryEditorVisible by remember { mutableStateOf(false) }
    var changelogVisible by remember { mutableStateOf(false) }
    var clearHistoryConfirmVisible by remember { mutableStateOf(false) }

    val downloadedModelIds by settingsViewModel.downloadedModelIds.collectAsState()

    val packageInfo = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (e: Exception) {
            null
        }
    }
    val versionName = packageInfo?.versionName ?: "0.3.0"

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DaexTheme.colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = "←",
                style = DaexTheme.typography.h1.copy(color = DaexTheme.colors.primary, fontSize = 24.sp),
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(8.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            BasicText(
                text = "settings",
                style = DaexTheme.typography.h1.copy(
                    color = DaexTheme.colors.onBackground,
                    letterSpacing = 2.sp,
                    fontSize = 18.sp
                )
            )
        }

        // Horizontal Tabs selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(width = 0.5.dp, color = DaexTheme.colors.onSurface.copy(alpha = 0.08f))
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            tabs.forEachIndexed { index, label ->
                val isActive = selectedTab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            settingsViewModel.triggerHapticFeedback(context)
                            selectedTab = index
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText(
                            text = label,
                            style = DaexTheme.typography.mono.copy(
                                color = if (isActive) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha = 0.5f),
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 11.sp
                            )
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.5f)
                                .height(2.dp)
                                .background(if (isActive) DaexTheme.colors.primary else Color.Transparent)
                        )
                    }
                }
            }
        }

        // Content panel based on selected tab
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (selectedTab) {
                0 -> { // TUNING / INFERENCE
                    item {
                        SectionHeader("generation")
                        SettingsCard {
                            SliderParameter(
                                label = "temperature",
                                value = inferenceTemperature,
                                valueRange = 0f..2f,
                                valueFormatter = { String.format(java.util.Locale.US, "%.2f", it) },
                                onValueChange = { settingsViewModel.setInferenceTemperature(it) },
                                primaryColor = DaexTheme.colors.primary,
                                subtitle = "strict (0.0) ─── creative (2.0)",
                                settingsViewModel = settingsViewModel
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            SliderParameter(
                                label = "Top-K",
                                value = inferenceTopK.toFloat(),
                                valueRange = 1f..100f,
                                valueFormatter = { it.toInt().toString() },
                                onValueChange = { settingsViewModel.setInferenceTopK(it.toInt()) },
                                primaryColor = DaexTheme.colors.primary,
                                settingsViewModel = settingsViewModel
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            SliderParameter(
                                label = "Top-P",
                                value = inferenceTopP,
                                valueRange = 0f..1f,
                                valueFormatter = { String.format(java.util.Locale.US, "%.2f", it) },
                                onValueChange = { settingsViewModel.setInferenceTopP(it) },
                                primaryColor = DaexTheme.colors.primary,
                                settingsViewModel = settingsViewModel
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            SliderParameter(
                                label = "max tokens",
                                value = maxTokens.toFloat(),
                                valueRange = 128f..4096f,
                                valueFormatter = { it.toInt().toString() + " tokens" },
                                onValueChange = { settingsViewModel.setMaxTokens(it.toInt()) },
                                primaryColor = DaexTheme.colors.primary,
                                subtitle = "concise (128) ─── detailed (4096)",
                                settingsViewModel = settingsViewModel
                            )
                        }
                    }

                    item {
                        SectionHeader("your instructions")
                        SettingsCard {
                            BasicText(
                                text = "added to ICARUS's personality",
                                style = DaexTheme.typography.mono.copy(
                                    color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                    fontSize = 10.sp
                                ),
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            BasicText(
                                text = "Icarus has a fixed core personality — instructions here are appended on top, not a replacement.",
                                style = DaexTheme.typography.body2.copy(
                                    color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                ),
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(100.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DaexTheme.colors.background)
                                    .border(0.5.dp, DaexTheme.colors.onSurface.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                BasicTextField(
                                    value = customSystemPrompt,
                                    onValueChange = { settingsViewModel.setCustomSystemPrompt(it) },
                                    modifier = Modifier.fillMaxSize(),
                                    textStyle = TextStyle(
                                        color = DaexTheme.colors.onBackground,
                                        fontSize = 13.sp
                                    ),
                                    cursorBrush = SolidColor(DaexTheme.colors.primary)
                                )
                                if (customSystemPrompt.isEmpty()) {
                                    BasicText(
                                        text = "e.g. \"Always answer in bullet points\"",
                                        style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.onSurface.copy(alpha = 0.3f))
                                    )
                                }
                            }
                        }
                    }

                    item {
                        SectionHeader("memory")
                        SettingsCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { 
                                        chatViewModel.loadCoreMemory()
                                        memoryEditorVisible = true 
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    BasicText(
                                        text = "memory",
                                        style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.onSurface)
                                    )
                                    BasicText(
                                        text = "review and edit what ICARUS remembers about you",
                                        style = DaexTheme.typography.body2.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.5f)
                                        )
                                    )
                                }
                                BasicText(
                                    text = "→",
                                    style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.primary)
                                )
                            }
                        }
                    }

                    item {
                        SectionHeader("agent")
                        SettingsCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = "speculative decoding (MTP)",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "a draft model speeds up output",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isSpeculativeDecodingEnabled,
                                    onCheckedChange = { settingsViewModel.setSpeculativeDecodingEnabled(it) }
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = "tools",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "let ICARUS use device sensors and apps",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isToolCallingEnabled,
                                    onCheckedChange = { settingsViewModel.setToolCallingEnabled(it) }
                                )
                            }

                            if (isToolCallingEnabled) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(DaexTheme.colors.onSurface.copy(alpha = 0.08f)))
                                Spacer(modifier = Modifier.height(12.dp))

                                ToolRegistry.ALL.forEach { toolEntry ->
                                    val enabled = toolEntry.id !in disabledToolIds
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            BasicText(
                                                text = toolEntry.label,
                                                style = DaexTheme.typography.mono.copy(
                                                    color = DaexTheme.colors.onSurface.copy(alpha = if (enabled) 0.9f else 0.4f),
                                                    fontSize = 12.sp
                                                )
                                            )
                                            BasicText(
                                                text = toolEntry.description,
                                                style = DaexTheme.typography.mono.copy(
                                                    color = DaexTheme.colors.onSurface.copy(alpha = 0.35f),
                                                    fontSize = 10.sp
                                                ),
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                        DaexSwitch(
                                            checked = enabled,
                                            onCheckedChange = { settingsViewModel.setToolEnabled(toolEntry.id, it) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SectionHeader("voice output")
                        SettingsCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = "read replies aloud",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "on-device Kokoro voice",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isTtsEnabled,
                                    onCheckedChange = { ttsViewModel.setTtsEnabled(it) }
                                )
                            }

                            if (isTtsEnabled) {
                                if (isTtsDownloaded) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        BasicText(
                                            text = "voice",
                                            style = DaexTheme.typography.mono.copy(
                                                color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                                fontSize = 10.sp
                                            )
                                        )
                                        BasicText(
                                            text = "delete engine",
                                            style = DaexTheme.typography.mono.copy(
                                                color = DaexTheme.colors.error,
                                                fontSize = 10.sp
                                            ),
                                            modifier = Modifier
                                                .clickable { ttsViewModel.deleteTtsModel() }
                                                .padding(vertical = 4.dp, horizontal = 8.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))

                                    val voiceProfiles = remember {
                                        listOf(
                                            VoiceProfile(0, "af_alloy", "Alloy", "Female ♀", "US"),
                                            VoiceProfile(1, "af_bella", "Bella", "Female ♀", "US"),
                                            VoiceProfile(2, "af_nicole", "Nicole", "Female ♀", "US"),
                                            VoiceProfile(3, "af_sarah", "Sarah", "Female ♀", "US"),
                                            VoiceProfile(4, "af_sky", "Sky", "Female ♀", "US"),
                                            VoiceProfile(5, "am_adam", "Adam", "Male ♂", "US"),
                                            VoiceProfile(6, "am_michael", "Michael", "Male ♂", "US"),
                                            VoiceProfile(7, "bf_emma", "Emma", "Female ♀", "UK"),
                                            VoiceProfile(8, "bf_isabella", "Isabella", "Female ♀", "UK"),
                                            VoiceProfile(9, "bm_george", "George", "Male ♂", "UK"),
                                            VoiceProfile(10, "bm_lewis", "Lewis", "Male ♂", "UK")
                                        )
                                    }

                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(voiceProfiles.size) { index ->
                                            val profile = voiceProfiles[index]
                                            val isSelected = ttsVoiceId == profile.id
                                            val cardBg = if (isSelected) DaexTheme.colors.primary.copy(alpha = 0.15f) else DaexTheme.colors.background
                                            val borderCl = if (isSelected) DaexTheme.colors.primary else DaexTheme.colors.onSurface.copy(alpha = 0.15f)
                                            
                                            Column(
                                                modifier = Modifier
                                                    .width(100.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(cardBg)
                                                    .border(1.dp, borderCl, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        ttsViewModel.setTtsVoiceId(profile.id)
                                                        settingsViewModel.triggerHapticFeedback(context, force = true, type = com.daex.android.ui.viewmodels.HapticType.TICK)
                                                    }
                                                    .padding(12.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                BasicText(
                                                    text = profile.displayName,
                                                    style = DaexTheme.typography.body2.copy(
                                                        color = DaexTheme.colors.onBackground,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                BasicText(
                                                    text = "${profile.region} • ${if (profile.gender.contains("Female")) "♀" else "♂"}",
                                                    style = DaexTheme.typography.mono.copy(
                                                        color = DaexTheme.colors.onSurface.copy(alpha = 0.5f),
                                                        fontSize = 9.sp
                                                    )
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    if (isTtsDownloading) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                BasicText(
                                                    text = "downloading",
                                                    style = DaexTheme.typography.body2.copy(color = DaexTheme.colors.onBackground)
                                                )
                                                BasicText(
                                                    text = "$ttsDownloadProgress%",
                                                    style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.primary)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(DaexTheme.colors.onBackground.copy(alpha = 0.05f))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth(ttsDownloadProgress / 100f)
                                                        .fillMaxHeight()
                                                        .background(DaexTheme.colors.primary)
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(DaexTheme.colors.primary.copy(alpha = 0.1f))
                                                .border(0.5.dp, DaexTheme.colors.primary.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                                .clickable { ttsViewModel.downloadTtsModel() }
                                                .padding(16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            BasicText(
                                                text = "download the voice engine (102 MB)",
                                                style = DaexTheme.typography.mono.copy(
                                                    color = DaexTheme.colors.primary,
                                                    fontSize = 12.sp
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                }

                1 -> { // APPEARANCE & THEME
                    item {
                        SectionHeader("appearance")
                        SettingsCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    BasicText(
                                        text = "dark mode",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "light mode reverses the scheme",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isDark,
                                    onCheckedChange = { settingsViewModel.setDarkMode(it) }
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            BasicText(
                                text = "colour scheme",
                                style = DaexTheme.typography.mono.copy(
                                    color = DaexTheme.colors.tones.dim,
                                    fontSize = 11.sp
                                ),
                                modifier = Modifier.padding(bottom = 12.dp)
                            )

                            // Schemes come from tokens.json, shared with the desktop TUI. Each
                            // swatch shows the scheme's 4-tone ramp as it will appear (reversed
                            // in light mode).
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                items(DesignTokens.schemes, key = { it.name }) { scheme ->
                                    val isSelected = scheme.name == colorScheme
                                    val ramp = if (isDark) scheme.ramp else scheme.ramp.reversed()
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { settingsViewModel.setColorScheme(scheme.name) }
                                            .padding(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .size(width = 52.dp, height = 36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(
                                                    width = if (isSelected) 2.dp else 1.dp,
                                                    color = if (isSelected) DaexTheme.colors.tones.white else DaexTheme.colors.tones.faint,
                                                    shape = RoundedCornerShape(8.dp)
                                                )
                                        ) {
                                            ramp.forEach { tone ->
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight()
                                                        .background(tone)
                                                )
                                            }
                                        }
                                        BasicText(
                                            text = scheme.name,
                                            style = DaexTheme.typography.mono.copy(
                                                color = if (isSelected) DaexTheme.colors.tones.white else DaexTheme.colors.tones.dim,
                                                fontSize = 11.sp
                                            ),
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            BasicText(
                                text = "ambient effects",
                                style = DaexTheme.typography.mono.copy(
                                    color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                    fontSize = 10.sp
                                ),
                                modifier = Modifier.padding(bottom = 12.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = "ambient aura",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "a soft glow that follows what ICARUS is doing",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isAuraEnabled,
                                    onCheckedChange = { settingsViewModel.setAuraEnabled(it) }
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            BasicText(
                                text = "haptics",
                                style = DaexTheme.typography.mono.copy(
                                    color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                    fontSize = 10.sp
                                ),
                                modifier = Modifier.padding(bottom = 12.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = "haptics",
                                        style = DaexTheme.typography.body1.copy(
                                            color = DaexTheme.colors.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    BasicText(
                                        text = "a tap on key buttons",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.4f),
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                DaexSwitch(
                                    checked = isHapticEnabled,
                                    onCheckedChange = { settingsViewModel.setHapticEnabled(it) }
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            ActionButton(
                                text = "test haptics",
                                color = DaexTheme.colors.primary,
                                onClick = { settingsViewModel.triggerHapticFeedback(context, force = true) }
                            )
                        }
                    }
                }

                2 -> { // SYSTEM DIAGNOSTICS & ACTIONS
                    item {
                        SectionHeader("this device")
                        settingsViewModel.deviceSpecs?.let { specs ->
                            SettingsCard {
                                val ramGb = String.format(java.util.Locale.US, "%.1f", specs.totalRAM / (1024.0 * 1024.0 * 1024.0))
                                val freeStorageGb = String.format(java.util.Locale.US, "%.1f", specs.freeStorage / (1024.0 * 1024.0 * 1024.0))

                                DiagnosticRow("phone", "${specs.manufacturer} ${specs.model}")
                                DiagnosticRow("SoC Board", specs.board)
                                DiagnosticRow("SoC Hardware", specs.hardware)
                                DiagnosticRow("memory", "${ramGb} GB RAM")
                                DiagnosticRow("free storage", "${freeStorageGb} GB")
                                DiagnosticRow("Vulkan", if (specs.hasVulkan) "supported" else "unsupported")
                                DiagnosticRow("LiteRT NPU Library", if (specs.npuSupported) "ready" else "unavailable")
                            }
                        }
                    }

                    item {
                        SectionHeader("documents")
                        SettingsCard {
                            if (uploadedFiles.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicText(
                                        text = "no documents yet",
                                        style = DaexTheme.typography.mono.copy(
                                            color = DaexTheme.colors.onSurface.copy(alpha = 0.3f),
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    uploadedFiles.forEach { fileName ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(DaexTheme.colors.onSurface.copy(alpha = 0.03f))
                                                .border(0.5.dp, DaexTheme.colors.onSurface.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            BasicText(
                                                text = fileName,
                                                style = DaexTheme.typography.body2.copy(
                                                    color = DaexTheme.colors.onSurface
                                                ),
                                                modifier = Modifier.weight(1f)
                                            )
                                            BasicText(
                                                text = "remove",
                                                style = DaexTheme.typography.mono.copy(
                                                    color = DaexTheme.colors.error,
                                                    fontSize = 11.sp
                                                ),
                                                modifier = Modifier
                                                    .clickable { chatViewModel.deleteUploadedFile(fileName) }
                                                    .padding(4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SectionHeader("data")
                        SettingsCard {
                            ActionButton(
                                text = "clear conversation history",
                                color = DaexTheme.colors.error,
                                onClick = { clearHistoryConfirmVisible = true }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            ActionButton(
                                text = "share debug logs",
                                color = DaexTheme.colors.primary,
                                onClick = { LogShareHelper.shareAppLogs(context) }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            ActionButton(
                                text = "changelog",
                                color = DaexTheme.colors.primary,
                                onClick = { changelogVisible = true }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            ActionButton(
                                text = "replay the tour",
                                color = DaexTheme.colors.primary,
                                onClick = onReplayOnboarding
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(DaexTheme.colors.onSurface.copy(alpha = 0.08f)))
                                Spacer(modifier = Modifier.height(12.dp))
                                BasicText(
                                    text = "v$versionName · LiteRT",
                                    style = DaexTheme.typography.mono.copy(
                                        color = DaexTheme.colors.onSurface.copy(alpha = 0.25f),
                                        fontSize = 11.sp
                                    )
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    ModelSelectorModal(
        visible = false,
        onClose = {},
        onSelect = {},
        onOpenMarketplace = {},
        downloadedModelIds = downloadedModelIds,
        onDelete = { settingsViewModel.deleteModel(it) }
    )

    MemoryEditorModal(
        visible = memoryEditorVisible,
        onClose = { memoryEditorVisible = false },
        initialContent = chatViewModel.coreMemoryText.collectAsState().value,
        onSave = { 
            chatViewModel.saveCoreMemory(it)
            memoryEditorVisible = false
        }
    )

    ChangelogModal(
        visible = changelogVisible,
        onClose = { changelogVisible = false }
    )

    ConfirmDialog(
        visible = clearHistoryConfirmVisible,
        title = "clear all history?",
        message = "This permanently deletes every conversation. This cannot be undone.",
        confirmLabel = "clear all",
        onConfirm = {
            chatViewModel.deleteAllConversations()
            onBack()
        },
        onDismiss = { clearHistoryConfirmVisible = false }
    )
    }
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        style = DaexTheme.typography.mono.copy(
            color = DaexTheme.colors.onSurface.copy(alpha = 0.5f),
            fontSize = 11.sp
        ),
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(
            text = label,
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.onSurface.copy(alpha = 0.5f), fontSize = 11.sp)
        )
        BasicText(
            text = value,
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.onSurface, fontSize = 11.sp)
        )
    }
}

@Composable
private fun SettingsCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DaexTheme.colors.surface)
            .border(
                width = 0.5.dp,
                color = DaexTheme.colors.onSurface.copy(alpha = 0.1f),
                shape = RoundedCornerShape(12.dp)
            )
            .padding(16.dp)
    ) {
        Column {
            content()
        }
    }
}

@Composable
private fun SliderParameter(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueFormatter: (Float) -> String,
    onValueChange: (Float) -> Unit,
    primaryColor: Color,
    subtitle: String? = null,
    settingsViewModel: SettingsViewModel? = null
) {
    val context = LocalContext.current
    var lastFormattedValue by remember(value) { mutableStateOf(valueFormatter(value)) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = label.uppercase(),
                style = DaexTheme.typography.mono.copy(
                    color = DaexTheme.colors.onSurface.copy(alpha = 0.5f),
                    fontSize = 11.sp
                )
            )
            BasicText(
                text = valueFormatter(value),
                style = DaexTheme.typography.mono.copy(
                    color = primaryColor,
                    fontSize = 11.sp
                )
            )
        }
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(2.dp))
            BasicText(
                text = subtitle,
                style = DaexTheme.typography.mono.copy(
                    color = DaexTheme.colors.onSurface.copy(alpha = 0.35f),
                    fontSize = 10.sp
                )
            )
        }
        Slider(
            value = value,
            onValueChange = { newValue ->
                val formatted = valueFormatter(newValue)
                if (formatted != lastFormattedValue) {
                    lastFormattedValue = formatted
                    settingsViewModel?.triggerHapticFeedback(context, type = HapticType.TICK)
                }
                onValueChange(newValue)
            },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = primaryColor,
                activeTrackColor = primaryColor,
                inactiveTrackColor = primaryColor.copy(alpha = 0.2f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ActionButton(text: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.05f))
            .border(0.5.dp, color.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        BasicText(
            text = text,
            style = DaexTheme.typography.body2.copy(color = color)
        )
    }
}

data class VoiceProfile(
    val id: Int,
    val name: String,
    val displayName: String,
    val gender: String,
    val region: String
)

