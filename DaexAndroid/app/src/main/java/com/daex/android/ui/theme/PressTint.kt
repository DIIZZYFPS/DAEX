package com.daex.android.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What a touch looks like everywhere in the app: the thing lights up faintly and fades, no ripple. */
data class PressTint(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Tint(interactionSource, color)
}

private class Tint(
    private val source: InteractionSource,
    private val color: Color
) : Modifier.Node(), DrawModifierNode {
    private val light = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var rising: Job? = null
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press, is FocusInteraction.Focus ->
                        rising = launch { light.animateTo(1f, tween(RISE_MS)) }
                    is PressInteraction.Release, is PressInteraction.Cancel, is FocusInteraction.Unfocus -> {
                        val before = rising
                        launch {
                            before?.join() // a short tap is seen too
                            light.animateTo(0f, tween(FADE_MS))
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (light.value > 0f) drawRect(color.copy(alpha = MOST * light.value))
    }

    private companion object {
        const val RISE_MS = 70
        const val FADE_MS = 320
        const val MOST = 0.07f
    }
}
