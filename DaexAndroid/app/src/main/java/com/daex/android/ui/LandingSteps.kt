package com.daex.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.daex.android.data.ModelManager
import com.daex.android.domain.Model
import com.daex.android.domain.ModelBank
import com.daex.android.framework.BackendType
import com.daex.android.framework.DeviceSpecs
import com.daex.android.ui.components.Choices
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ModelStatus
import com.daex.android.ui.viewmodels.SettingsViewModel
import java.util.Locale

private const val BYTES_UNIT = 1024.0

private val HARDWARE_ALIASES = mapOf(
    "sm8850" to listOf("sm8850", "canoe", "cliffs", "s948"),
    "sm8750" to listOf("sm8750", "sun", "s938"),
    "sm8650" to listOf("sm8650", "pineapple", "s928"),
    "tensor g5" to listOf("g5", "laguna")
)

private data class ModelSupport(
    val isDownloaded: Boolean = false,
    val hasRam: Boolean = true,
    val hasStorage: Boolean = true,
    val shortfall: Long = 0L
) {
    val canProceed: Boolean get() = hasRam && (isDownloaded || hasStorage)
}

@Suppress("FunctionNaming")
@Composable
internal fun EngineSetupSlide(
    settingsViewModel: SettingsViewModel,
    modelManager: ModelManager,
    isReplay: Boolean,
    onEngineChosen: () -> Unit,
    onUseDesktop: () -> Unit
) {
    val tones = DaexTheme.colors.tones
    val specs = settingsViewModel.deviceSpecs
    val currentModel by settingsViewModel.currentModel.collectAsState()
    val modelStatus by settingsViewModel.modelStatus.collectAsState()
    val compatible = remember(specs) {
        ModelBank.generativeModels.filter { it.targetHardware == null || isHardwareMatch(it.targetHardware, specs) }
    }
    val recommended = remember(compatible) {
        compatible.firstOrNull { BackendType.NPU in it.supportedBackends }
            ?: compatible.firstOrNull { BackendType.CPU in it.supportedBackends }
            ?: compatible.firstOrNull()
    }
    val families = remember(compatible) { compatible.groupBy { it.familyId }.values.toList() }
    val hasNpu = recommended?.supportedBackends?.contains(BackendType.NPU) == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BasicText("where he runs", style = DaexTheme.typography.h2.copy(color = tones.white, fontSize = 20.sp))
        BasicText(
            text = "pick an on-device engine for this phone, or pair with your desktop.",
            style = DaexTheme.typography.body2.copy(color = tones.dim, fontSize = 13.sp, lineHeight = 19.sp)
        )
        specs?.let { HardwareSummaryPill(it, hasNpu) }

        families.forEach { variants ->
            SetupFamilyCard(
                variants = variants,
                recommended = recommended,
                currentModel = currentModel,
                isReady = modelStatus == ModelStatus.READY,
                isReplay = isReplay,
                modelManager = modelManager,
                onActivate = { chosen, alreadyActive ->
                    if (!alreadyActive) settingsViewModel.loadModel(chosen)
                    onEngineChosen()
                }
            )
        }

        Spacer(Modifier.height(4.dp))
        WordButton(
            text = "or use a desktop instead",
            modifier = Modifier.fillMaxWidth(),
            color = tones.soft,
            onClick = onUseDesktop
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Suppress("FunctionNaming")
@Composable
private fun HardwareSummaryPill(specs: DeviceSpecs, hasNpu: Boolean) {
    val tones = DaexTheme.colors.tones
    val chip = when {
        hasNpu && specs.socModel.isNotBlank() -> "${specs.socModel} NPU"
        hasNpu -> "NPU ready"
        specs.hasVulkan -> "GPU ready"
        else -> "CPU"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DaexTheme.colors.onSurface.copy(alpha = 0.04f))
            .border(0.5.dp, hairline(), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LitDot(true)
        BasicText(
            text = "${specs.model} · ${formatStorage(specs.totalRAM)} RAM · $chip",
            style = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 11.sp)
        )
    }
}

@Suppress("FunctionNaming", "LongParameterList")
@Composable
private fun SetupFamilyCard(
    variants: List<Model>,
    recommended: Model?,
    currentModel: Model?,
    isReady: Boolean,
    isReplay: Boolean,
    modelManager: ModelManager,
    onActivate: (Model, Boolean) -> Unit
) {
    val initialModel = remember(variants, currentModel, recommended) {
        variants.find { it.id == currentModel?.id }
            ?: variants.find { it.id == recommended?.id }
            ?: variants.first()
    }
    val sizes = remember(variants) { variants.map { it.sizeName }.distinct() }
    var selectedSize by remember(initialModel) { mutableStateOf(initialModel.sizeName) }
    val sizeVariants = remember(variants, selectedSize) { variants.filter { it.sizeName == selectedSize } }
    var variantIndex by remember(sizeVariants, initialModel) {
        val preferred = sizeVariants.indexOfFirst { it.id == initialModel.id }.takeIf { it >= 0 }
            ?: sizeVariants.indexOfFirst { it.id == recommended?.id }.coerceAtLeast(0)
        mutableIntStateOf(preferred)
    }
    val active = sizeVariants.getOrElse(variantIndex) { variants.first() }
    val isCurrentActive = isReplay && isReady && currentModel?.id == active.id

    var support by remember(active) { mutableStateOf(ModelSupport()) }
    LaunchedEffect(active) {
        val spec = modelManager.checkSpecSupport(active)
        support = ModelSupport(
            isDownloaded = modelManager.isModelDownloaded(active),
            hasRam = spec.hasEnoughRAM,
            hasStorage = spec.hasEnoughStorage,
            shortfall = (active.size - spec.freeSpace).coerceAtLeast(0L)
        )
    }

    Group {
        Column(
            modifier = Modifier.padding(16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FamilyCardHeader(active.familyName, isRecommended = active.id == recommended?.id)
            if (sizes.size > 1) {
                Choices(sizes.map { it to it }, selectedSize, { selectedSize = it })
            }
            if (sizeVariants.size > 1) {
                Choices(
                    options = sizeVariants.mapIndexed { idx, item -> idx to item.variantName },
                    picked = variantIndex,
                    onPick = { variantIndex = it }
                )
            }
            BasicText(
                text = friendlyModelNote(active),
                style = DaexTheme.typography.body2.copy(
                    color = DaexTheme.colors.tones.dim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            )
            FamilyCardFooter(active, support, isCurrentActive) { onActivate(active, isCurrentActive) }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun FamilyCardHeader(familyName: String, isRecommended: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            text = familyName,
            style = DaexTheme.typography.body1.copy(
                color = DaexTheme.colors.tones.white,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp
            )
        )
        if (isRecommended) {
            BasicText(
                text = "recommended",
                style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.primary, fontSize = 10.sp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(DaexTheme.colors.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun FamilyCardFooter(
    model: Model,
    support: ModelSupport,
    isCurrentActive: Boolean,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (!support.canProceed) {
        val warning = if (!support.hasRam) {
            "needs more RAM than this phone has"
        } else {
            "free ${formatStorage(support.shortfall)} to download"
        }
        BasicText(warning, style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.error, fontSize = 11.sp))
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = "${formatStorage(model.size)} · ${formatStorage(model.requiredRAM)} RAM",
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.hint, fontSize = 11.sp)
        )
        val label = when {
            isCurrentActive -> "keep current"
            support.isDownloaded -> "use engine"
            else -> "download"
        }
        WordButton(text = label, strong = true, enabled = support.canProceed) {
            if (!support.isDownloaded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                if (granted != PackageManager.PERMISSION_GRANTED) {
                    notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            onConfirm()
        }
    }
}

private fun friendlyModelNote(model: Model): String = when {
    BackendType.NPU in model.supportedBackends ->
        "${model.familyName} ${model.sizeName} compiled for your phone's NPU — fast replies with low battery draw."
    model.sizeName == "E4B" ->
        "${model.familyName} ${model.sizeName} on mobile CPU/GPU — stronger reasoning, larger download."
    else ->
        "${model.familyName} ${model.sizeName} on mobile CPU/GPU — compact and runs anywhere."
}

private fun isHardwareMatch(targetHardware: String, specs: DeviceSpecs?): Boolean {
    if (specs == null) return false
    val target = targetHardware.lowercase().trim()
    val fields = listOf(specs.socModel, specs.board, specs.hardware, specs.model)
        .map { it.lowercase().trim() }
        .filter { it.isNotEmpty() }
    val needles = HARDWARE_ALIASES[target] ?: listOf(target)
    return fields.any { field -> needles.any { needle -> field.contains(needle) || needle.contains(field) } }
}

private fun formatStorage(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val index = kotlin.math.floor(kotlin.math.log(bytes.toDouble(), BYTES_UNIT))
        .toInt()
        .coerceIn(0, units.lastIndex)
    val value = bytes / Math.pow(BYTES_UNIT, index.toDouble())
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
