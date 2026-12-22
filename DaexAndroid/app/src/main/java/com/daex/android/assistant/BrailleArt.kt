@file:Suppress("MagicNumber")

package com.daex.android.assistant

import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.daex.android.ui.theme.DaexTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Heavy Braille Wavefront + subtle Blackwall Passover AGSL shaders (API 33+).
// 1. WAVEFRONT_BLACKWALL_AGSL runs over the real captured screenshot (onHandleScreenshot /
//    PixelCopy) so underlying UI pixels physically refract, micro-shear horizontally, split
//    chromatically, and quantize into live 2x4 Braille dot cells as the heavy wave climbs.
// 2. WAVEFRONT_FALLBACK_AGSL runs transparently over the live app when no screenshot is available
//    (FLAG_SECURE windows or when Android's screen-analysis toggles are turned off).

private const val INVOKE_WAVE_MS = 1900
private const val DISMISS_WAVE_MS = 280
private const val NANOS_PER_SEC = 1_000_000_000f
private const val SETTLE_SCALE_DROP = 0.022f
private const val SETTLE_CORNER_DP = 16f
private const val AMP_FLOOR_ACTIVE = 0.42f
private const val AMP_FLOOR_IDLE = 0.28f

private val HEAVY_WAVE_EASING = CubicBezierEasing(0.32f, 0.08f, 0.22f, 1.0f)
private val BRAILLE_BAR_LEVELS = charArrayOf('⠀', '⢀', '⢠', '⢰', '⢸', '⣀', '⣠', '⣴', '⣾')

private const val WAVEFRONT_BLACKWALL_AGSL = """
    uniform shader contents;
    uniform float2 iResolution;
    uniform float iProgress;
    uniform float iTime;
    uniform float iAmplitude;
    uniform float iDismiss;
    uniform float4 iPrimary;
    uniform float4 iBright;
    uniform float4 iBurn;
    uniform float4 iVoid;

    float luma(half3 c) {
        return dot(float3(c), float3(0.299, 0.587, 0.114));
    }

    float hash11(float p) {
        p = fract(p * 0.1031);
        p *= p + 33.33;
        p *= p + p;
        return fract(p);
    }

    float2 clampPx(float2 p) {
        return clamp(p, float2(0.0), iResolution - float2(1.0));
    }

    float brailleDot(float2 fragCoord, float2 subCell, float dotRadius) {
        float2 local = fract(fragCoord / subCell) - float2(0.5);
        float2 scaled = local * float2(1.0, subCell.y / subCell.x);
        return 1.0 - smoothstep(dotRadius - 0.08, dotRadius + 0.06, length(scaled));
    }

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(iResolution, float2(1.0));
        float aspect = iResolution.x / max(iResolution.y, 1.0);
        float2 origin = float2(0.5, 0.97);
        float2 delta = float2((uv.x - origin.x) * aspect, uv.y - origin.y);
        float dist = length(delta);
        float2 dir = delta / max(dist, 0.0001);
        float2 dirPx = float2(dir.x / aspect, dir.y);

        float keep = 1.0 - iDismiss;
        float envelope = smoothstep(0.0, 0.05, iProgress) * (1.0 - smoothstep(0.86, 1.0, iProgress)) * keep;
        float radius = iProgress * 1.28;
        float width = 0.155 + 0.04 * iAmplitude;
        float bandDist = (dist - radius) / width;
        float band = exp(-bandDist * bandDist * 2.1) * envelope;
        float crest = exp(-pow((dist - radius) / 0.032, 2.0)) * envelope;
        // Subtle Blackwall passover leading hairline curving cleanly across the wavefront arc.
        float passLine = exp(-pow((dist - radius) / 0.0085, 2.0)) * envelope;

        // Heavy radial refractive bulge.
        float wave = sin((dist - radius) * 30.0 - iTime * 3.2);
        float warpPx = (wave * 24.0 + 18.0 * crest) * band;

        // Subtle Blackwall horizontal scan-slice micro-shear (~38% blend inside the wave band).
        float sliceId = floor(fragCoord.y / 16.0);
        float jitter = (hash11(sliceId + floor(iTime * 7.0) * 0.37) - 0.5) * 2.0;
        float shearPx = (jitter * 0.72 + sin(uv.y * 82.0 - iTime * 6.5) * 0.32) * 15.0 * band;

        float2 samplePx = clampPx(fragCoord - dirPx * warpPx + float2(shearPx, 0.0));

        // Combined radial + horizontal primary-channel chromatic separation.
        float splitRad = 10.0 * band + 8.5 * crest;
        float splitHoriz = 6.5 * band + 3.5 * passLine;
        half4 baseC = contents.eval(samplePx);
        half rC = contents.eval(clampPx(samplePx + dirPx * splitRad + float2(splitHoriz, 0.0))).r;
        half bC = contents.eval(clampPx(samplePx - dirPx * splitRad - float2(splitHoriz, 0.0))).b;
        half3 refracted = half3(rC, baseC.g, bC);

        // Gentle bottom-weighted atmospheric dim behind the wave so the pill & card read clearly.
        float passed = smoothstep(radius + 0.02, radius - 0.14, dist) * smoothstep(0.0, 0.08, iProgress);
        float settledDim = mix(0.12, 0.36, smoothstep(0.32, 1.0, uv.y)) * passed * keep;
        float3 outRgb = float3(refracted) * (1.0 - settledDim);
        outRgb = mix(outRgb, iVoid.rgb, settledDim * 0.50);

        // Live 2x4 Braille dot-matrix pixel quantization driven by real screen luminance + edges.
        if (band > 0.04) {
            float2 subCell = float2(11.0, 12.0);
            float2 blockUv = fract(fragCoord / float2(22.0, 48.0));
            float gutter = step(0.04, blockUv.x) * step(blockUv.x, 0.96) *
                step(0.03, blockUv.y) * step(blockUv.y, 0.97);
            float2 subCenter = (floor(fragCoord / subCell) + float2(0.5)) * subCell;
            float2 warpedSub = clampPx(subCenter - dirPx * warpPx * 0.72 + float2(shearPx * 0.65, 0.0));

            half3 s0 = contents.eval(warpedSub).rgb;
            half3 sx = contents.eval(clampPx(warpedSub + float2(subCell.x, 0.0))).rgb;
            half3 sy = contents.eval(clampPx(warpedSub + float2(0.0, subCell.y))).rgb;
            float lum = luma(s0);
            float edge = clamp((abs(lum - luma(sx)) + abs(lum - luma(sy))) * 4.1, 0.0, 1.0);
            float energy = clamp(edge * 1.15 + lum * 1.05 + crest * 0.42, 0.0, 1.0);

            float dotMask = brailleDot(fragCoord, subCell, mix(0.16, 0.39, energy)) * gutter;
            float active = smoothstep(0.12, 0.40, energy);
            float3 dotTint = mix(iPrimary.rgb, iBright.rgb, clamp(energy * 0.85 + crest * 0.4, 0.0, 1.0));
            dotTint = mix(dotTint, iBurn.rgb, (crest * 0.65 + passLine * 0.55) * edge);

            float brailleMix = clamp(band * 0.86 + crest * 0.24, 0.0, 0.95);
            float3 matrixBg = mix(outRgb * 0.16, iVoid.rgb, 0.72);
            float3 matrixCol = matrixBg + dotTint * dotMask * (0.28 + 1.18 * active);
            outRgb = mix(outRgb, matrixCol, brailleMix);
        }

        // Crisp curved Blackwall passover hairline along the wavefront leading edge.
        float3 arcCol = mix(iPrimary.rgb, iBright.rgb, 0.65);
        outRgb += arcCol * (crest * (0.26 + 0.14 * iAmplitude) + passLine * 0.46);

        // Quiet breathing bottom horizon glow once the wave settles.
        float bottomGlow = exp(-pow((1.0 - uv.y) / 0.11, 2.0)) *
            smoothstep(0.45, 1.0, iProgress) * (0.14 + 0.12 * iAmplitude) * keep;
        outRgb += iPrimary.rgb * bottomGlow;

        return half4(half3(clamp(outRgb, 0.0, 1.0)), 1.0);
    }
"""

private const val WAVEFRONT_FALLBACK_AGSL = """
    uniform float2 iResolution;
    uniform float iProgress;
    uniform float iTime;
    uniform float iAmplitude;
    uniform float iDismiss;
    uniform float4 iPrimary;
    uniform float4 iBright;
    uniform float4 iBurn;

    float hash11(float p) {
        p = fract(p * 0.1031);
        p *= p + 33.33;
        p *= p + p;
        return fract(p);
    }

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(iResolution, float2(1.0));
        float aspect = iResolution.x / max(iResolution.y, 1.0);
        float2 origin = float2(0.5, 0.97);
        float2 delta = float2((uv.x - origin.x) * aspect, uv.y - origin.y);
        float dist = length(delta);

        float keep = 1.0 - iDismiss;
        float envelope = smoothstep(0.0, 0.05, iProgress) * (1.0 - smoothstep(0.86, 1.0, iProgress)) * keep;
        float radius = iProgress * 1.28;
        float width = 0.145 + 0.04 * iAmplitude;
        float bandDist = (dist - radius) / width;
        float band = exp(-bandDist * bandDist * 2.2) * envelope;
        float passLine = exp(-pow((dist - radius) / 0.0085, 2.0)) * envelope;

        // Subtle translucent Blackwall horizontal streaks along the moving wave band.
        float sliceId = floor(fragCoord.y / 16.0);
        float streakNoise = hash11(sliceId + floor(iTime * 7.0) * 0.37);
        float streak = smoothstep(0.68, 0.98, streakNoise) * band * 0.38;

        // 2x4 Braille dot-matrix crest shimmer.
        float2 subCell = float2(11.0, 12.0);
        float2 local = fract(fragCoord / subCell) - float2(0.5);
        float d = length(local * float2(1.0, subCell.y / subCell.x));
        float dotMask = 1.0 - smoothstep(0.18, 0.38, d);
        float cellHash = hash11(dot(floor(fragCoord / subCell), float2(12.9898, 78.233)) + floor(iTime * 8.0) * 0.13);
        float brailleAlpha = band * dotMask * (0.20 + 0.58 * cellHash);

        // Soft bottom-weighted atmospheric veil so the underlying app stays crisp and readable.
        float veilAlpha = mix(0.10, 0.44, smoothstep(0.28, 1.0, uv.y)) * smoothstep(0.0, 0.35, iProgress);
        float bottomGlow = exp(-pow((1.0 - uv.y) / 0.11, 2.0)) *
            smoothstep(0.45, 1.0, iProgress) * (0.18 + 0.14 * iAmplitude);

        float3 glowTint = mix(iPrimary.rgb, iBright.rgb, clamp(passLine * 0.8 + cellHash * 0.35, 0.0, 1.0));
        glowTint = mix(glowTint, iBurn.rgb, passLine * 0.35);

        float waveAlpha = clamp(brailleAlpha + passLine * 0.62 + streak, 0.0, 0.82);
        float glowAlpha = clamp(waveAlpha + bottomGlow, 0.0, 0.82);
        float alpha = clamp(veilAlpha + glowAlpha * 0.85, 0.0, 0.88) * keep;
        float3 rgb = (glowTint * waveAlpha + iPrimary.rgb * bottomGlow) * keep;
        return half4(half3(clamp(rgb, 0.0, 1.0)), alpha);
    }
"""

/**
 * Generates a sleek Unicode Braille voice monitor ribbon reacting to [amplitude] and [phase].
 */
internal fun sleekBrailleMonitor(columns: Int, amplitude: Float, phase: Float): String = buildString(columns) {
    val amp = amplitude.coerceIn(0.32f, 1f)
    for (i in 0 until columns) {
        val norm = i.toFloat() / (columns - 1).coerceAtLeast(1)
        val env = sin(norm * PI).toFloat().coerceAtLeast(0.24f)
        val w1 = abs(sin(phase + i * 0.62f))
        val w2 = abs(cos(phase * 1.5f - i * 0.41f))
        val level = ((w1 * 0.6f + w2 * 0.4f) * env * amp * BRAILLE_BAR_LEVELS.size).toInt()
            .coerceIn(1, BRAILLE_BAR_LEVELS.lastIndex)
        append(BRAILLE_BAR_LEVELS[level])
    }
}

/**
 * Full-screen Heavy Wavefront + subtle Blackwall Passover backdrop.
 * When [screenshot] is provided on API 33+, physically refracts, micro-shears, chromatically
 * splits, and Braille-quantizes the real pixels of the foreground app; otherwise renders a
 * translucent AGSL passover transparently over the live screen.
 */
@Suppress("FunctionNaming", "LongMethod")
@Composable
internal fun WavefrontScreenBackdrop(
    screenshot: Bitmap?,
    invokeNonce: Int,
    active: Boolean,
    amplitude: Float,
    exiting: Boolean = false
) {
    val colors = DaexTheme.colors
    val bright = colors.ramp.getOrElse(3) { colors.icarus }
    val burn = colors.burn
    val voidBg = colors.background

    var animTime by remember { mutableFloatStateOf(0f) }
    val invokeProgress = remember { Animatable(0f) }
    val dismissProgress = remember { Animatable(0f) }

    LaunchedEffect(invokeNonce) {
        dismissProgress.snapTo(0f)
        invokeProgress.snapTo(0f)
        invokeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = INVOKE_WAVE_MS, easing = HEAVY_WAVE_EASING)
        )
    }

    LaunchedEffect(exiting, invokeNonce) {
        if (!exiting) {
            dismissProgress.snapTo(0f)
        } else {
            dismissProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = DISMISS_WAVE_MS, easing = FastOutSlowInEasing)
            )
        }
    }

    LaunchedEffect(Unit) {
        val startNs = System.nanoTime()
        while (true) {
            withFrameNanos { now ->
                animTime = (now - startNs) / NANOS_PER_SEC
            }
        }
    }

    val liveAmp = if (active) amplitude.coerceIn(AMP_FLOOR_ACTIVE, 1f) else AMP_FLOOR_IDLE
    val progress = invokeProgress.value
    val dismiss = dismissProgress.value
    val keep = 1f - dismiss

    if (screenshot != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val settleScale = 1f - SETTLE_SCALE_DROP * smoothstep(0.18f, 1f, progress) * keep
        val cornerDp = (SETTLE_CORNER_DP * smoothstep(0.10f, 0.92f, progress) * keep).dp
        val shader = remember { RuntimeShader(WAVEFRONT_BLACKWALL_AGSL) }
        Box(modifier = Modifier.fillMaxSize().background(voidBg.copy(alpha = keep))) {
            Image(
                bitmap = screenshot.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = settleScale
                        scaleY = settleScale
                    }
                    .clip(RoundedCornerShape(cornerDp))
                    .graphicsLayer {
                        shader.setFloatUniform(
                            "iResolution",
                            size.width.coerceAtLeast(1f),
                            size.height.coerceAtLeast(1f)
                        )
                        shader.setFloatUniform("iProgress", progress)
                        shader.setFloatUniform("iTime", animTime)
                        shader.setFloatUniform("iAmplitude", liveAmp)
                        shader.setFloatUniform("iDismiss", dismiss)
                        shader.setFloatUniform(
                            "iPrimary",
                            colors.primary.red,
                            colors.primary.green,
                            colors.primary.blue,
                            1f
                        )
                        shader.setFloatUniform("iBright", bright.red, bright.green, bright.blue, 1f)
                        shader.setFloatUniform("iBurn", burn.red, burn.green, burn.blue, 1f)
                        shader.setFloatUniform("iVoid", voidBg.red, voidBg.green, voidBg.blue, 1f)
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(shader, "contents")
                            .asComposeRenderEffect()
                    }
            )
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(WAVEFRONT_FALLBACK_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        Canvas(modifier = Modifier.fillMaxSize()) {
            shader.setFloatUniform(
                "iResolution",
                size.width.coerceAtLeast(1f),
                size.height.coerceAtLeast(1f)
            )
            shader.setFloatUniform("iProgress", progress)
            shader.setFloatUniform("iTime", animTime)
            shader.setFloatUniform("iAmplitude", liveAmp)
            shader.setFloatUniform("iDismiss", dismiss)
            shader.setFloatUniform(
                "iPrimary",
                colors.primary.red,
                colors.primary.green,
                colors.primary.blue,
                1f
            )
            shader.setFloatUniform("iBright", bright.red, bright.green, bright.blue, 1f)
            shader.setFloatUniform("iBurn", burn.red, burn.green, burn.blue, 1f)
            drawRect(brush = brush)
        }
    } else {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.12f * progress * keep),
                    0.55f to Color.Black.copy(alpha = 0.22f * progress * keep),
                    1f to Color.Black.copy(alpha = 0.56f * progress * keep)
                )
            )
        }
    }
}

/**
 * Sleek translucent voice waveform drawn softly inside the bottom of the floating voice monitor
 * pill, matching ExecutionScreen's composer wave language.
 */
internal fun DrawScope.drawSleekVoiceGlow(
    phase: Float,
    amplitude: Float,
    color: Color,
    alpha: Float
) {
    if (alpha <= 0.01f) return
    val baseY = size.height * 0.62f
    val amp = (size.height * 0.30f * amplitude.coerceIn(0.18f, 1f))
    val path = Path().apply {
        moveTo(0f, size.height)
        val step = 10
        var x = 0
        while (x <= size.width.toInt()) {
            val xf = x.toFloat()
            val env = sin((xf / size.width.coerceAtLeast(1f)) * PI).toFloat()
            val wave = sin(xf * 0.022f + phase) * 0.65f +
                cos(xf * 0.014f - phase * 0.75f) * 0.35f
            lineTo(xf, baseY + wave * amp * env)
            x += step
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(color.copy(alpha = alpha * 0.28f), Color.Transparent),
            startY = baseY - amp,
            endY = size.height
        )
    )
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
