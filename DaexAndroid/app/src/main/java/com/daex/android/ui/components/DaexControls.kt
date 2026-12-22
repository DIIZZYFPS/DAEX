package com.daex.android.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.daex.android.ui.theme.DaexTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// How the app's controls look and move: hairlines, a faint tint and a lit dot or pill for what is
// on, pressed things give a little, and everything settles on a spring.

/** A tick under the finger when a control changes, if haptics are on. */
val LocalTick = staticCompositionLocalOf<() -> Unit> { {} }

const val HAIRLINE_DP = 0.5f
private const val HAIRLINE_ALPHA = 0.14f
private const val TINT_ALPHA = 0.14f
private const val GIVE = 0.96f
private const val SETTLE_DAMPING = 0.8f
private const val SETTLE_STIFFNESS = 420f

fun settle() = spring<Float>(dampingRatio = SETTLE_DAMPING, stiffness = SETTLE_STIFFNESS)

private val glide = CubicBezierEasing(a = 0.22f, b = 1f, c = 0.36f, d = 1f)
private const val SLIDE_MS = 380
private const val APPEAR_MS = 200
private const val LEAVE_MS = 110
private const val IN_PART = 4
private const val OUT_PART = 8

/** One page giving way to another: deeper comes from the right, the way back from the left. */
fun pageTransition(deeper: Boolean): ContentTransform {
    val side = if (deeper) 1 else -1
    val slide = tween<IntOffset>(SLIDE_MS, easing = glide)
    val come = slideInHorizontally(slide) { side * it / IN_PART } + fadeIn(tween(APPEAR_MS, delayMillis = LEAVE_MS / 2))
    val go = slideOutHorizontally(slide) { -side * it / OUT_PART } + fadeOut(tween(LEAVE_MS))
    return come togetherWith go
}

/** Gives under the finger, as the app's round buttons do. */
fun Modifier.gives(source: InteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val quick = spring<Float>(stiffness = Spring.StiffnessMedium)
    val scale by animateFloatAsState(if (pressed) GIVE else 1f, quick, label = "give")
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** The colour of the thin lines around cards, fields and controls. */
@Composable
fun hairline(): Color = DaexTheme.colors.onSurface.copy(alpha = HAIRLINE_ALPHA)

/** Rows that belong together, on one card. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DaexTheme.colors.surface)
            .border(HAIRLINE_DP.dp, hairline(), shape),
        content = content
    )
}

/** A few choices side by side; a lit pill slides to the one that is picked. */
@Composable
fun <T> Choices(
    options: List<Pair<T, String>>,
    picked: T,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** Share the width evenly instead of fitting the words. */
    fill: Boolean = false
) {
    val colors = DaexTheme.colors
    val tick = LocalTick.current
    val index = options.indexOfFirst { it.first == picked }.coerceAtLeast(0)
    val at = animateFloatAsState(index.toFloat(), settle(), label = "choice")
    val slots = remember(options.size) { mutableStateMapOf<Int, Rect>() }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.05f))
            .border(HAIRLINE_DP.dp, hairline(), CircleShape)
            .padding(3.dp)
            .drawBehind { pill(slots, at.value.coerceIn(0f, options.lastIndex.toFloat()), colors.primary) }
    ) {
        options.forEachIndexed { i, (value, label) ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .then(if (fill) Modifier.weight(1f) else Modifier)
                    .onPlaced { slots[i] = it.boundsInParent() }
                    .clip(CircleShape)
                    .selectable(
                        selected = i == index,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab
                    ) {
                        if (i != index) {
                            tick()
                            onPick(value)
                        }
                    }
                    .heightIn(min = 38.dp)
                    .padding(horizontal = if (fill) 6.dp else 18.dp, vertical = 8.dp)
            ) {
                BasicText(
                    text = label,
                    maxLines = 1,
                    style = DaexTheme.typography.mono.copy(fontSize = 13.sp),
                    color = { lerp(colors.primary, colors.tones.tool, abs(at.value - i).coerceIn(0f, 1f)) }
                )
            }
        }
    }
}

private fun DrawScope.pill(slots: Map<Int, Rect>, at: Float, color: Color) {
    val from = slots[floor(at).toInt()] ?: return
    val to = slots[ceil(at).toInt()] ?: return
    val slot = androidx.compose.ui.geometry.lerp(from, to, at - floor(at))
    val round = CornerRadius(slot.height / 2)
    drawRoundRect(color.copy(alpha = TINT_ALPHA), slot.topLeft, slot.size, round)
    drawRoundRect(color.copy(alpha = 0.8f), slot.topLeft, slot.size, round, style = Stroke(HAIRLINE_DP.dp.toPx()))
}

/** On or off: a small dot that crosses a hairline track and lights up. The row around it reacts. */
@Composable
fun DaexSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = DaexTheme.colors
    val at by animateFloatAsState(if (checked) 1f else 0f, settle(), label = "switch")
    Canvas(modifier.size(width = 46.dp, height = 26.dp)) {
        val lit = at.coerceIn(0f, 1f)
        val round = CornerRadius(size.height / 2)
        val line = HAIRLINE_DP.dp.toPx()
        val middle = size.height / 2
        val dot = Offset(middle + (size.width - size.height) * at, middle)
        drawRoundRect(
            lerp(colors.onSurface.copy(alpha = 0.05f), colors.primary.copy(alpha = TINT_ALPHA), lit),
            cornerRadius = round
        )
        drawRoundRect(
            lerp(colors.onSurface.copy(alpha = 0.25f), colors.primary, lit),
            topLeft = Offset(line / 2, line / 2),
            size = Size(size.width - line, size.height - line),
            cornerRadius = round,
            style = Stroke(line)
        )
        glow(colors.primary, dot, middle, lit)
        drawCircle(
            color = lerp(colors.tones.dim, colors.primary, lit),
            radius = lerp(4.dp.toPx(), 6.dp.toPx(), lit),
            center = dot
        )
    }
}

private fun DrawScope.glow(color: Color, center: Offset, radius: Float, strength: Float) {
    if (strength <= 0f || radius <= 0f) return
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = 0.4f * strength), Color.Transparent), center, radius),
        radius,
        center
    )
}

/** Beside the one that is picked from a list. */
@Composable
fun LitDot(on: Boolean) {
    val color = DaexTheme.colors.primary
    val lit by animateFloatAsState(if (on) 1f else 0f, settle(), label = "dot")
    Canvas(Modifier.size(20.dp)) {
        glow(color, center, size.minDimension / 2, lit.coerceIn(0f, 1f))
        drawCircle(color, 4.dp.toPx() * lit.coerceAtLeast(0f))
    }
}

/** A value on a thin line, with a lit dot that swells while it's held. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaexSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    says: Modifier = Modifier
) {
    val colors = DaexTheme.colors
    val source = remember { MutableInteractionSource() }
    val dragged by source.collectIsDraggedAsState()
    val pressed by source.collectIsPressedAsState()
    val held by animateFloatAsState(if (dragged || pressed) 1f else 0f, settle(), label = "held")
    val part = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value = value,
        onValueChange = onChange,
        modifier = says,
        valueRange = range,
        interactionSource = source,
        thumb = {
            Canvas(Modifier.size(22.dp)) {
                val grown = held.coerceIn(0f, 1f)
                glow(colors.primary, center, size.minDimension * lerp(0.6f, 1.1f, grown), lerp(0.5f, 1f, grown))
                drawCircle(colors.primary, lerp(5.dp.toPx(), 8.dp.toPx(), grown))
            }
        },
        track = {
            Canvas(Modifier.fillMaxWidth().heightIn(min = 4.dp)) {
                val y = center.y
                val end = size.width * part
                val thick = 2.dp.toPx()
                val rest = colors.onSurface.copy(alpha = 0.16f)
                drawLine(rest, Offset(0f, y), Offset(size.width, y), thick, StrokeCap.Round)
                drawLine(colors.primary.copy(alpha = 0.8f), Offset(0f, y), Offset(end, y), thick, StrokeCap.Round)
            }
        }
    )
}
