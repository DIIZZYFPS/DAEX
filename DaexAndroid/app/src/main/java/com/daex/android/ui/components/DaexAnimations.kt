package com.daex.android.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.daex.android.ui.theme.DaexTheme

private const val LOGO_CYCLE_MS = 4200
private const val LOGO_STAGGER_MS = 280
private const val LOGO_TIP_FLEX_X = 2.6f
private const val LOGO_TIP_FLEX_Y = -1.82f
private const val LOGO_SHIMMER = 0.06f

@Suppress("MagicNumber")
private val WING_PINIONS = listOf(
    WingPinion(
        baseLeft = Offset(15f, 83f),
        outerElbow = Offset(37f, 39f),
        tip = Offset(77f, 11f),
        innerElbow = Offset(43.5f, 42.5f),
        baseRight = Offset(24f, 83f),
        alpha = 1.0f,
        hasIcarusTip = true
    ),
    WingPinion(
        baseLeft = Offset(31f, 83f),
        outerElbow = Offset(48.5f, 48f),
        tip = Offset(81f, 25.25f),
        innerElbow = Offset(54.5f, 51f),
        baseRight = Offset(39f, 83f),
        alpha = 0.78f
    ),
    WingPinion(
        baseLeft = Offset(46f, 83f),
        outerElbow = Offset(59f, 57f),
        tip = Offset(84.5f, 39.15f),
        innerElbow = Offset(64.2f, 59.6f),
        baseRight = Offset(53f, 83f),
        alpha = 0.54f
    ),
    WingPinion(
        baseLeft = Offset(60f, 83f),
        outerElbow = Offset(68.5f, 66f),
        tip = Offset(87.5f, 52.7f),
        innerElbow = Offset(73f, 68.2f),
        baseRight = Offset(66f, 83f),
        alpha = 0.34f
    )
)

/**
 * DAEX's precision-machined 4-blade Icarus mark. Single closed polygon facets keep the signature
 * geometric knee sharp with zero seam; [ambient] extends only the needle tips along the 35° axis.
 */
@Suppress("FunctionNaming", "MagicNumber")
@Composable
fun DaexLogo(
    size: Dp = 24.dp,
    ambient: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = DaexTheme.colors
    val bright = colors.ramp.getOrElse(3) { colors.primary }
    val tipFlexes = rememberPinionFlexes(ambient)

    Canvas(modifier = modifier.size(size)) {
        val scale = this.size.minDimension / 100f
        WING_PINIONS.forEachIndexed { index, pinion ->
            drawPinion(
                pinion = pinion,
                scale = scale,
                flex = tipFlexes[index].value,
                primary = colors.primary,
                bright = bright,
                icarus = colors.icarus
            )
        }
    }
}

@Composable
private fun rememberPinionFlexes(ambient: Boolean): List<State<Float>> {
    if (!ambient) return remember { WING_PINIONS.map { mutableFloatStateOf(0f) } }
    val transition = rememberInfiniteTransition(label = "logo_breeze")
    return WING_PINIONS.mapIndexed { index, _ ->
        val peakAt = (index * LOGO_STAGGER_MS + LOGO_CYCLE_MS / 2).coerceAtMost(LOGO_CYCLE_MS - 1)
        val startAt = index * LOGO_STAGGER_MS
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = LOGO_CYCLE_MS
                    0f at 0 using FastOutSlowInEasing
                    0f at startAt using FastOutSlowInEasing
                    1f at peakAt using FastOutSlowInEasing
                    0f at LOGO_CYCLE_MS
                },
                repeatMode = RepeatMode.Restart
            ),
            label = "pinion_flex_$index"
        )
    }
}

@Suppress("LongParameterList", "MagicNumber")
private fun DrawScope.drawPinion(
    pinion: WingPinion,
    scale: Float,
    flex: Float,
    primary: Color,
    bright: Color,
    icarus: Color
) {
    val dx = flex * LOGO_TIP_FLEX_X
    val dy = flex * LOGO_TIP_FLEX_Y
    val tip = Offset((pinion.tip.x + dx) * scale, (pinion.tip.y + dy) * scale)
    val path = Path().apply {
        moveTo(pinion.baseLeft.x * scale, pinion.baseLeft.y * scale)
        lineTo(pinion.outerElbow.x * scale, pinion.outerElbow.y * scale)
        lineTo(tip.x, tip.y)
        lineTo(pinion.innerElbow.x * scale, pinion.innerElbow.y * scale)
        lineTo(pinion.baseRight.x * scale, pinion.baseRight.y * scale)
        close()
    }
    val alpha = (pinion.alpha * (1f + LOGO_SHIMMER * flex)).coerceIn(0f, 1f)
    val tipColor = if (pinion.hasIcarusTip) icarus else bright
    val brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to primary.copy(alpha = alpha * 0.92f),
            0.6f to bright.copy(alpha = alpha),
            1.0f to tipColor.copy(alpha = alpha)
        ),
        start = Offset(pinion.baseLeft.x * scale, pinion.baseLeft.y * scale),
        end = tip
    )
    drawPath(path = path, brush = brush)
}

@Suppress("LongParameterList")
private data class WingPinion(
    val baseLeft: Offset,
    val outerElbow: Offset,
    val tip: Offset,
    val innerElbow: Offset,
    val baseRight: Offset,
    val alpha: Float,
    val hasIcarusTip: Boolean = false
)

/**
 * A quiet braille-style spinner, like the TUI's live line: a short trail of lit dots walks
 * around a 2x4 dot cell. Lit dots use the scheme's brightest ramp tone, the trail fades through
 * the middle tones (the ramp is reversed in light mode, so this reads as ink there).
 */
@Composable
fun DaexLoader(
    size: Dp = 40.dp
) {
    val ramp = DaexTheme.colors.ramp
    val transition = rememberInfiniteTransition(label = "loader_transition")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = LOADER_PATH.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 960, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "loader_phase"
    )

    Canvas(modifier = Modifier.size(size)) {
        val cell = this.size.minDimension
        val gapX = cell * LOADER_GAP_X
        val gapY = cell * LOADER_GAP_Y
        val r = cell * LOADER_DOT_RADIUS
        val ox = this.size.width / 2 - gapX / 2
        val oy = this.size.height / 2 - gapY * 1.5f
        val head = phase.toInt()
        LOADER_PATH.forEachIndexed { i, (col, row) ->
            val behind = ((head - i) % LOADER_PATH.size + LOADER_PATH.size) % LOADER_PATH.size
            // the head in the brightest tone, its trail through the middle tones, the rest faint
            val tone = (ramp.size - 1 - behind).coerceAtLeast(1)
            val base = ramp.getOrElse(tone) { Color.Gray }
            val color = if (behind >= ramp.size - 1) base.copy(alpha = LOADER_REST_ALPHA) else base
            drawCircle(color = color, radius = r, center = Offset(ox + col * gapX, oy + row * gapY))
        }
    }
}

private const val LOADER_GAP_X = 0.30f
private const val LOADER_GAP_Y = 0.20f
private const val LOADER_DOT_RADIUS = 0.065f
private const val LOADER_REST_ALPHA = 0.35f

/** The 2x4 braille cell, walked clockwise: (column, row). */
private val LOADER_PATH = listOf(0 to 0, 1 to 0, 1 to 1, 1 to 2, 1 to 3, 0 to 3, 0 to 2, 0 to 1)

/**
 * The workspace's ambient background aura, reusable outside ExecutionScreen (e.g. onboarding).
 * Same visual language as the ExecutionScreen aura: two radial-gradient circles with a slow
 * breathing pulse and accelerometer tilt-parallax. `intensity` (0..1) scales both circles'
 * alphas so the effect can fade in progressively.
 */
@Composable
fun AmbientAura(
    intensity: Float,
    modifier: Modifier = Modifier,
    color: Color = DaexTheme.colors.primary,
    tiltEnabled: Boolean = true
) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(android.content.Context.SENSOR_SERVICE) as android.hardware.SensorManager
    }
    val accelerometer = remember(sensorManager) {
        sensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
    }

    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }

    DisposableEffect(tiltEnabled, accelerometer) {
        if (!tiltEnabled || accelerometer == null) return@DisposableEffect onDispose {}

        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent?) {
                event?.let {
                    val rawX = it.values[0]
                    val rawY = it.values[1]
                    tiltX = tiltX + 0.1f * (rawX - tiltX)
                    tiltY = tiltY + 0.1f * (rawY - tiltY)
                }
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }

        sensorManager.registerListener(listener, accelerometer, android.hardware.SensorManager.SENSOR_DELAY_UI)
        onDispose { sensorManager.unregisterListener(listener) }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "AmbientAuraPulse")
    val auraScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "AmbientAuraScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (intensity <= 0f) return@drawBehind

                val maxShiftX = 35.dp.toPx()
                val maxShiftY = 35.dp.toPx()
                val shiftX = (-tiltX * 4.5f.dp.toPx()).coerceIn(-maxShiftX, maxShiftX)
                val shiftY = (tiltY * 4.5f.dp.toPx()).coerceIn(-maxShiftY, maxShiftY)

                val rightCenter = Offset(
                    x = size.width * 0.85f + shiftX,
                    y = size.height * 0.35f + shiftY
                )
                val rightRadius = size.width * 0.8f * auraScale
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = 0.16f * intensity),
                            color.copy(alpha = 0.16f * 0.4f * intensity),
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
                    y = size.height * 0.75f + shiftY
                )
                val leftRadius = size.width * 0.6f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = 0.08f * intensity),
                            Color.Transparent
                        ),
                        center = leftCenter,
                        radius = leftRadius
                    ),
                    center = leftCenter,
                    radius = leftRadius
                )
            }
    )
}
