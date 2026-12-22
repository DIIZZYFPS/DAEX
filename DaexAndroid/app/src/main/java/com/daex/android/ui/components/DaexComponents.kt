package com.daex.android.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.daex.android.ui.theme.DaexTheme

@Composable
fun Modifier.liquidGlass(
    radius: Float = 20f,
    alpha: Float = 0.8f,
    color: Color = Color.Black
): Modifier {
    return this.then(
        Modifier
            .graphicsLayer {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    renderEffect = android.graphics.RenderEffect
                        .createBlurEffect(radius, radius, android.graphics.Shader.TileMode.DECAL)
                        .asComposeRenderEffect()
                }
            }
            .background(color.copy(alpha = alpha))
    )
}

@Composable
fun DaexButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = DaexTheme.colors.primary,
    useDefaultPadding: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.95f else 1f, label = "button_scale")
    val alpha by animateFloatAsState(if (!enabled) 0.5f else 1f, label = "button_alpha")

    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(backgroundColor.copy(alpha = backgroundColor.alpha * alpha))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .let { 
                if (useDefaultPadding) it.padding(horizontal = 16.dp, vertical = 12.dp) else it 
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun DaexTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = DaexTheme.typography.body1.copy(color = DaexTheme.colors.onBackground),
    backgroundColor: Color = DaexTheme.colors.surface,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .padding(12.dp),
        textStyle = textStyle,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        minLines = minLines,
        maxLines = maxLines,
        cursorBrush = SolidColor(DaexTheme.colors.primary),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    androidx.compose.foundation.text.BasicText(
                        text = placeholder,
                        style = textStyle.copy(color = textStyle.color.copy(alpha = 0.4f))
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
fun DaexSendIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.25f, h * 0.45f)
            lineTo(w * 0.5f, h * 0.2f)
            lineTo(w * 0.75f, h * 0.45f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.2f),
            end = Offset(w * 0.5f, h * 0.8f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun DaexMicIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Mic capsule
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.35f, h * 0.15f),
            size = Size(w * 0.3f, h * 0.45f),
            cornerRadius = CornerRadius(w * 0.15f, w * 0.15f),
            style = Stroke(width = 2.dp.toPx())
        )
        // Mic cradle
        val cradlePath = Path().apply {
            moveTo(w * 0.2f, h * 0.4f)
            quadraticTo(w * 0.5f, h * 0.75f, w * 0.8f, h * 0.4f)
        }
        drawPath(
            path = cradlePath,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
        // Stem
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.65f),
            end = Offset(w * 0.5f, h * 0.85f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun DaexStopIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.28f, h * 0.28f),
            size = Size(w * 0.44f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
        )
    }
}

/**
 * The live-voice waveform from the workspace input bar: three layered sine paths with
 * edge-tapering envelopes and vertical-gradient fills. Shared between ExecutionScreen's
 * input bar and the onboarding voice-mode preview so both render the identical effect.
 * `phase` animates the wave motion, `amplitude` (0..1) scales wave height, `alpha`
 * fades the whole waveform in/out.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVoiceWaveform(
    phase: Float,
    amplitude: Float,
    color: Color,
    alpha: Float
) {
    if (alpha <= 0f) return
    val baseLineY = size.height * 0.5f
    val widthF = size.width
    val piF = kotlin.math.PI.toFloat()

    val path1 = Path()
    val amplitude1 = 4.dp.toPx() + (amplitude * 10.dp.toPx())
    path1.moveTo(0f, size.height)
    for (x in 0..size.width.toInt() step 10) {
        val xf = x.toFloat()
        val envelope = kotlin.math.sin(xf / widthF * piF)
        val sineVal = kotlin.math.sin(xf * 0.01f + phase)
        val y = baseLineY + sineVal * amplitude1 * 0.4f * envelope
        path1.lineTo(xf, y)
    }
    path1.lineTo(size.width, size.height)
    path1.close()
    drawPath(
        path = path1,
        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(color.copy(alpha = alpha * 0.25f), Color.Transparent),
            startY = baseLineY - amplitude1,
            endY = size.height
        )
    )

    val path2 = Path()
    val amplitude2 = 6.dp.toPx() + (amplitude * 14.dp.toPx())
    path2.moveTo(0f, size.height)
    for (x in 0..size.width.toInt() step 10) {
        val xf = x.toFloat()
        val envelope = kotlin.math.sin(xf / widthF * piF)
        val sineVal = kotlin.math.sin(xf * 0.015f - phase * 2.0f + 1.0f)
        val y = baseLineY + sineVal * amplitude2 * 0.6f * envelope
        path2.lineTo(xf, y)
    }
    path2.lineTo(size.width, size.height)
    path2.close()
    drawPath(
        path = path2,
        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(color.copy(alpha = alpha * 0.40f), Color.Transparent),
            startY = baseLineY - amplitude2,
            endY = size.height
        )
    )

    val path3 = Path()
    val amplitude3 = 8.dp.toPx() + (amplitude * 18.dp.toPx())
    path3.moveTo(0f, size.height)
    for (x in 0..size.width.toInt() step 10) {
        val xf = x.toFloat()
        val envelope = kotlin.math.sin(xf / widthF * piF)
        val sineVal = kotlin.math.sin(xf * 0.02f + phase * 3.0f + 2.5f)
        val y = baseLineY + sineVal * amplitude3 * 0.8f * envelope
        path3.lineTo(xf, y)
    }
    path3.lineTo(size.width, size.height)
    path3.close()
    drawPath(
        path = path3,
        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(color.copy(alpha = alpha * 0.60f), Color.Transparent),
            startY = baseLineY - amplitude3,
            endY = size.height
        )
    )
}

