package com.daex.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.Route
import com.daex.android.ui.theme.DaexTheme
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.hypot

/**
 * The picture on a card. It keeps moving while the card is open, and rests once it is answered. It
 * only dithers in when the card is new (`isFresh`).
 */
@Suppress("FunctionNaming")
@Composable
fun CardFigure(card: ActionCard, isFresh: Boolean, modifier: Modifier = Modifier) {
    val figure = remember(card.kind, card.forecast) { Figure.of(card) }
    val mood = Mood.of(card.state)
    val end = DotArt.seconds(mood)
    val from = when {
        isFresh -> 0f
        end.isFinite() -> end
        else -> DotArt.DITHER_S
    }
    val at by rememberTime(mood, end, from, still = end)
    DotCanvas(
        modifier = modifier.size((DotArt.WIDTH * FIGURE_PITCH_DP).dp, (DotArt.HEIGHT * FIGURE_PITCH_DP).dp),
        pitchDp = FIGURE_PITCH_DP,
        radialFade = true
    ) { DotArt.draw(figure, mood, at) }
}

/** The way there, plotted in dots, and a pip that takes it, again and again. */
@Suppress("FunctionNaming")
@Composable
fun RoutePlot(route: Route, mode: String?, isSearching: Boolean, isFresh: Boolean, modifier: Modifier = Modifier) {
    val trip = route.trips[mode]
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / ROUTE_PITCH_DP).toInt().coerceAtLeast(MIN_ROUTE_COLS) / 2 * 2
        val art = remember(columns, trip, mode) {
            RouteArt(columns, ROUTE_ROWS, trip?.path, RouteArt.gait(mode, trip != null))
        }
        val end = if (isSearching) 0f else art.seconds
        val at by rememberTime(mode to isSearching, DotArt.STILL, from = if (isFresh) 0f else end, still = end)
        DotCanvas(
            modifier = Modifier.fillMaxWidth().height((ROUTE_ROWS * ROUTE_PITCH_DP).dp),
            pitchDp = ROUTE_PITCH_DP,
            radialFade = false
        ) {
            art.draw(if (isSearching) at else at % (art.seconds + PAUSE_S), isSearching)
        }
    }
}

/**
 * Seconds since `what` began, in a terminal's steps, until `end`. The first one starts at `from`,
 * later ones at 0. Without animations on the phone it stays at `still`.
 */
@Composable
private fun rememberTime(what: Any, end: Float, from: Float, still: Float): State<Float> {
    val last = remember { arrayOf(what) }
    val start = remember(what) { if (last[0] == what) from else 0f }
    val at = remember(what) { mutableFloatStateOf(start) }
    LaunchedEffect(what) {
        last[0] = what
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) {
            at.floatValue = still
            return@LaunchedEffect
        }
        val begin = withFrameNanos { it }
        while (at.floatValue < end) {
            val steps = withFrameNanos { (it - begin) / STEP_NANOS }
            // Only a new step is a new picture.
            at.floatValue = (start + steps / DotArt.STEPS_PER_SECOND.toFloat()).coerceAtMost(end)
        }
    }
    return at
}

/**
 * Draws a fine stippled dot matrix in the scheme's ramp. Unlit dots fade smoothly toward the edges
 * so the figure sits organically on the card backdrop with no hard rectangular patch. Brightest
 * dots (level 3) carry a subtle soft bloom.
 */
@Suppress("FunctionNaming")
@Composable
private fun DotCanvas(
    modifier: Modifier,
    pitchDp: Float,
    radialFade: Boolean,
    dots: () -> Dots
) {
    val colors = DaexTheme.colors
    val density = LocalDensity.current
    val wantedPitch = with(density) { pitchDp.dp.toPx() }
    Canvas(modifier) {
        val picture = dots()
        val pitchX = size.width / picture.width
        val pitchY = size.height / picture.height
        val pitch = minOf(pitchX, pitchY, wantedPitch * MAX_PITCH_SCALE)
        val offsetX = (size.width - picture.width * pitch) / 2f + pitch / 2f
        val offsetY = (size.height - picture.height * pitch) / 2f + pitch / 2f
        val r = pitch * RADIUS
        val glowR = r * BLOOM_RADIUS
        val halfW = (picture.width - 1).coerceAtLeast(1) / 2f
        val halfH = (picture.height - 1).coerceAtLeast(1) / 2f
        picture.each { x, y ->
            val level = picture[x, y]
            val center = Offset(offsetX + x * pitch, offsetY + y * pitch)
            if (level == 0) {
                val fade = unlitFade(x, y, halfW, halfH, radialFade)
                if (fade > MIN_UNLIT_FADE) {
                    drawCircle(colors.onSurface.copy(alpha = UNLIT * fade), r * UNLIT_RADIUS_SCALE, center)
                }
            } else {
                val tone = colors.ramp.getOrElse(level) { colors.primary }
                if (level >= BRIGHT_LEVEL) {
                    drawCircle(tone.copy(alpha = BLOOM_ALPHA), glowR, center)
                }
                drawCircle(tone, r, center)
            }
        }
    }
}

private fun unlitFade(x: Int, y: Int, halfW: Float, halfH: Float, radial: Boolean): Float {
    val nx = (x - halfW) / halfW
    val ny = (y - halfH) / halfH
    val edge = if (radial) {
        1f - smoothstep(RADIAL_START, RADIAL_END, hypot(nx, ny))
    } else {
        val fx = 1f - smoothstep(RECT_START, RECT_END, kotlin.math.abs(nx))
        val fy = 1f - smoothstep(RECT_START, RECT_END, kotlin.math.abs(ny))
        fx * fy
    }
    return edge.coerceIn(0f, 1f)
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (SMOOTHSTEP_SCALE - 2f * t)
}

private const val FIGURE_PITCH_DP = 1.95f
private const val ROUTE_PITCH_DP = 2.15f
private const val MAX_PITCH_SCALE = 1.15f
private const val RADIUS = 0.37f
private const val UNLIT_RADIUS_SCALE = 0.78f
private const val UNLIT = 0.036f
private const val MIN_UNLIT_FADE = 0.02f
private const val BRIGHT_LEVEL = 3
private const val BLOOM_RADIUS = 2.0f
private const val BLOOM_ALPHA = 0.14f
private const val RADIAL_START = 0.45f
private const val RADIAL_END = 1.05f
private const val RECT_START = 0.72f
private const val RECT_END = 1.02f
private const val SMOOTHSTEP_SCALE = 3f
private const val MIN_ROUTE_COLS = 40

/** How long the pip stays before it sets out again. */
private const val PAUSE_S = 2f
private const val ROUTE_ROWS = 28
private const val STEP_NANOS = 1_000_000_000L / DotArt.STEPS_PER_SECOND
