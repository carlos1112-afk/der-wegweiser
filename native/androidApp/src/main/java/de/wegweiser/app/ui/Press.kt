package de.wegweiser.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Rückmeldung aller Bedienelemente: Beim Drücken ändert sich die Fläche sofort und klingt beim
 * Loslassen kurz aus; mit Tastatur oder Schalter gewählt, trägt sie einen klaren Rahmen.
 */
data class PressIndication(private val shape: Shape, private val onVolt: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, shape, onVolt)
}

private class PressNode(private val source: InteractionSource, private val shape: Shape, private val onVolt: Boolean) :
    Modifier.Node(), DrawModifierNode {
    private val pressed = Animatable(0f)
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> launch { pressed.snapTo(1f) }
                    is PressInteraction.Release, is PressInteraction.Cancel -> launch { pressed.animateTo(0f, Motion.calm()) }
                    is FocusInteraction.Focus -> { focused = true; invalidateDraw() }
                    is FocusInteraction.Unfocus -> { focused = false; invalidateDraw() }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed.value == 0f && !focused) return
        val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@draw)) }
        if (pressed.value > 0f) drawPath(edge, if (onVolt) Palette.Ink else Palette.Paper, pressed.value * if (onVolt) 0.22f else 0.14f)
        // Innen gezeichnet, damit der Rahmen auch am Bildschirmrand und an der Pfeilspitze ganz zu sehen ist.
        if (focused) clipPath(edge) { drawPath(edge, if (onVolt) Palette.Paper else Palette.Volt, style = Stroke(6.dp.toPx())) }
    }
}

/** Antippbare Fläche in ihrer Form. */
fun Modifier.press(shape: Shape, onVolt: Boolean = false, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier =
    clip(shape).clickable(interactionSource = null, indication = PressIndication(shape, onVolt), enabled = enabled, role = role, onClick = onClick)
