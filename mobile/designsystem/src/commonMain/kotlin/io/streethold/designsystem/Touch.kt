package io.streethold.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What a touch looks like on everything without a shape of its own: soft light with round ends, a little wider than what
 * is touched, in place of a square cut close around the words. What clips itself to a shape keeps that shape.
 */
internal object Touch : IndicationNodeFactory {
    private val across = 8.dp
    private val above = 4.dp

    /** Up to one line high it is a pill; what is taller has the corners of a card. */
    internal fun corner(height: Dp): Dp = if (height <= 58.dp) height / 2 else 18.dp

    override fun create(interactionSource: InteractionSource): DelegatableNode = Light(interactionSource)
    override fun hashCode() = 1
    override fun equals(other: Any?) = other === this

    private class Light(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private val shown = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                val on = mutableSetOf<Interaction>()
                var last: Job? = null
                source.interactions.collect {
                    val was = on.isNotEmpty()
                    when (it) {
                        is PressInteraction.Press, is FocusInteraction.Focus -> on += it
                        is PressInteraction.Release -> on -= it.press
                        is PressInteraction.Cancel -> on -= it.press
                        is FocusInteraction.Unfocus -> on -= it.focus
                    }
                    if (on.isNotEmpty() == was) return@collect
                    val before = last
                    last = if (was) launch {
                        // A quick tap is seen too.
                        before?.join()
                        shown.animateTo(0f, tween(260))
                    } else {
                        before?.cancel()
                        launch { shown.animateTo(1f, tween(80)) }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (shown.value == 0f) return
            val x = across.toPx()
            val y = above.toPx()
            val room = Size(size.width + 2 * x, size.height + 2 * y)
            drawRoundRect(FitColors.White, Offset(-x, -y), room, CornerRadius(corner(room.height.toDp()).toPx()), alpha = 0.12f * shown.value)
        }
    }
}
