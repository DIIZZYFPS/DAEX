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
        modifier.size((DotArt.WIDTH * PITCH_DP + DotArt.WIDTH / 2 * GAP_DP).dp, heightOf(DotArt.HEIGHT))
    ) { DotArt.draw(figure, mood, at) }
}

/** The way there, plotted in dots, and a pip that takes it, again and again. */
@Suppress("FunctionNaming")
@Composable
fun RoutePlot(route: Route, mode: String?, isSearching: Boolean, isFresh: Boolean, modifier: Modifier = Modifier) {
    val trip = route.trips[mode]
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / (PITCH_DP + GAP_DP / 2)).toInt() / 2 * 2
        val art = remember(columns, trip, mode) {
            RouteArt(columns, ROUTE_ROWS, trip?.path, RouteArt.gait(mode, trip != null))
        }
        val end = if (isSearching) 0f else art.seconds
        val at by rememberTime(mode to isSearching, DotArt.STILL, from = if (isFresh) 0f else end, still = end)
        DotCanvas(Modifier.fillMaxWidth().height(heightOf(ROUTE_ROWS))) {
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

/** Draws dots in the scheme's ramp, spaced like braille characters. The unlit ones are just there. */
@Suppress("FunctionNaming")
@Composable
private fun DotCanvas(modifier: Modifier, dots: () -> Dots) {
    val colors = DaexTheme.colors
    val off = colors.onSurface.copy(alpha = UNLIT)
    val density = LocalDensity.current
    val wantedPitch = with(density) { PITCH_DP.dp.toPx() }
    val wantedGap = with(density) { GAP_DP.dp.toPx() }
    Canvas(modifier) {
        val picture = dots()
        // To the edge, also when the width isn't a whole number of characters.
        val fit = size.width / (picture.width * wantedPitch + (picture.width / 2 - 1) * wantedGap)
        val pitch = wantedPitch * fit
        val gap = wantedGap * fit
        val r = pitch * RADIUS
        picture.each { x, y ->
            val level = picture[x, y]
            drawCircle(
                if (level == 0) off else colors.ramp.getOrElse(level) { colors.primary },
                r,
                Offset(x * pitch + x / 2 * gap + r, y * pitch + y / CELL_ROWS * gap + r)
            )
        }
    }
}

private fun heightOf(rows: Int) = (rows * PITCH_DP + rows / CELL_ROWS * GAP_DP).dp

private const val PITCH_DP = 2.6f
private const val GAP_DP = 0.8f
private const val RADIUS = 0.38f
private const val UNLIT = 0.05f

/** How long the pip stays before it sets out again. */
private const val PAUSE_S = 2f
private const val ROUTE_ROWS = 24
private const val CELL_ROWS = 4
private const val STEP_NANOS = 1_000_000_000L / DotArt.STEPS_PER_SECOND
