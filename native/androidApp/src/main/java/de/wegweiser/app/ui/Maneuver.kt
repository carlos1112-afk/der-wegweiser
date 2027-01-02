package de.wegweiser.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import der.wegweiser.georouter.contracts.ManeuverAction

/** Wie nah die nächste Anweisung ist, allein aus der echten Entfernung. */
enum class Proximity {
    FAR, NEAR, CLOSE;

    companion object {
        const val NEAR_M = 200.0
        const val CLOSE_M = 50.0

        fun of(inM: Double?): Proximity = when {
            inM == null || !inM.isFinite() || inM > NEAR_M -> FAR
            inM > CLOSE_M -> NEAR
            else -> CLOSE
        }

        /** Wie dringend sie ist: Geradeaus verlangt nichts, drängt also auch kurz davor nicht. */
        fun urgency(action: ManeuverAction, inM: Double?): Proximity =
            of(inM).let { if (action == ManeuverAction.STRAIGHT && it == CLOSE) NEAR else it }

        /** Lage auf dem letzten Stück vor der Abbiegung: 0 = noch mindestens [NEAR_M], 1 = an der Abbiegung. */
        fun approach(inM: Double?): Float =
            if (inM == null || !inM.isFinite()) 0f else (1.0 - inM / NEAR_M).coerceIn(0.0, 1.0).toFloat()
    }
}

/** Linksabbiegen spiegelt die ganze Anzeige: Die Linie läuft dann rechts und schwenkt nach links. */
fun isLeft(action: ManeuverAction): Boolean = action == ManeuverAction.TURN_LEFT || action == ManeuverAction.SLIGHT_LEFT

/** Maße der Abbiegung in dp, für die Karte und für die reine Pfeilansicht. */
/** [slightDrop]: Die schräge Spitze ragt höher als der Querbalken einer Abbiegung, über der Karte liegt die Form daher tiefer. */
private class ManeuverSize(val widths: List<Float>, val barY: Float, val radius: Float, val rider: Float, val slightDrop: Float, val ground: Color)

private val SIDE = ManeuverSize(listOf(16f, 20f, 26f), barY = 34f, radius = 30f, rider = 1.1f, slightDrop = 12f, ground = Palette.Ink)
private val LARGE = ManeuverSize(listOf(22f, 30f, 38f), barY = 52f, radius = 46f, rider = 1.4f, slightDrop = 0f, ground = Palette.Black)

/**
 * Die Linie selbst wird zum Abbiegepfeil. Je näher die Abbiegung, desto kräftiger die Linie und desto
 * weiter oben der Fahrer; beides kommt aus der echten Entfernung [inM]. Jede neue Abbiegung steht sofort richtig.
 */
@Composable
fun Modifier.maneuverLine(action: ManeuverAction, id: Any, inM: Double?, large: Boolean): Modifier {
    val spec = if (large) LARGE else SIDE
    return key(id) {
        val width by animateFloatAsState(spec.widths[Proximity.urgency(action, inM).ordinal], Motion.calm(), label = "Stärke")
        val approach by animateFloatAsState(Proximity.approach(inM), Motion.calm(), label = "Annäherung")
        drawBehind {
            val mirror = if (isLeft(action)) -1f else 1f
            scale(mirror, 1f, pivot = center) { maneuver(action, spec, width, approach) }
        }
    }
}

private fun DrawScope.maneuver(action: ManeuverAction, spec: ManeuverSize, widthDp: Float, approach: Float) {
    val u = 1.dp.toPx()
    val x = laneX()
    val width = even(widthDp.dp)
    val barY = spec.barY * u
    val head = width * 1.3f
    val reach = 24 * u * spec.rider
    // Höchste Stelle des Fahrers: Dort berührt seine Spitze den Beginn der Biegung.
    val top = reach + when (action) {
        ManeuverAction.TURN_LEFT, ManeuverAction.TURN_RIGHT -> barY + spec.radius * u
        ManeuverAction.SLIGHT_LEFT, ManeuverAction.SLIGHT_RIGHT -> barY + (spec.radius * 1.2f + spec.slightDrop) * u
        ManeuverAction.STRAIGHT -> barY + head
        ManeuverAction.ROUNDABOUT -> barY + ROUNDABOUT_RADIUS * u
        ManeuverAction.ARRIVE -> barY + 24 * u * spec.rider
    }
    val bottom = (size.height - 26 * u * spec.rider).coerceAtLeast(top)
    val riderY = lerp(bottom, top, approach)

    drawLine(Palette.Volt, Offset(x, size.height), Offset(x, riderY), even(Weight.Ridden))
    when (action) {
        ManeuverAction.TURN_LEFT, ManeuverAction.TURN_RIGHT -> {
            val r = spec.radius * u
            val tip = Offset(size.width - CONTENT_END.toPx(), barY)
            val path = Path().apply {
                moveTo(x, riderY); lineTo(x, barY + r)
                arcTo(Rect(x, barY, x + 2 * r, barY + 2 * r), 180f, 90f, false)
                lineTo(tip.x - head * 0.9f, barY)
            }
            drawPath(path, Palette.Volt, style = Stroke(width))
            arrowHead(tip, 1f, 0f, head)
        }
        ManeuverAction.SLIGHT_LEFT, ManeuverAction.SLIGHT_RIGHT -> {
            val bendY = barY + (spec.radius * 1.2f + spec.slightDrop) * u
            val run = spec.radius * 1.2f * u + head * 0.1f
            val inHead = head * 0.25f
            val tip = Offset(x + run + head * 0.75f, bendY - run - head * 0.75f)
            val path = Path().apply { moveTo(x, riderY); lineTo(x, bendY); lineTo(x + run + inHead, bendY - run - inHead) }
            drawPath(path, Palette.Volt, style = Stroke(width, join = StrokeJoin.Round))
            arrowHead(tip, DIAGONAL, -DIAGONAL, head)
        }
        ManeuverAction.STRAIGHT -> {
            val tip = Offset(x, barY - head * 0.9f)
            drawLine(Palette.Volt, Offset(x, riderY), Offset(x, tip.y + head * 0.9f), width)
            arrowHead(tip, 0f, -1f, head)
        }
        // Die Ausfahrt steht im Text; gezeichnet wird nur, was sicher ist: ein Kreis gegen den Uhrzeiger.
        ManeuverAction.ROUNDABOUT -> {
            val r = ROUNDABOUT_RADIUS * u
            val thin = even((ROUNDABOUT_WIDTH * widthDp / spec.widths.last()).dp)
            val box = Rect(x - r, barY - r, x + r, barY + r)
            drawCircle(Palette.Rule, r, Offset(x, barY), style = Stroke(thin))
            // Ein Zug aus Zufahrt und Kreis, damit an der Einmündung keine Kerbe bleibt.
            val path = Path().apply { moveTo(x, riderY); lineTo(x, barY + r); arcTo(box, 90f, -250f, false) }
            drawPath(path, Palette.Volt, style = Stroke(thin, join = StrokeJoin.Round))
            arrowHead(Offset(x - r + thin * 0.1f, barY + thin * 0.9f), 0f, 1f, thin * 1.5f)
        }
        ManeuverAction.ARRIVE -> {
            drawLine(Palette.Volt, Offset(x, riderY), Offset(x, barY), width * 0.7f)
            milestone(x, barY, spec.rider * 1.1f)
        }
    }
    rider(x, riderY, spec.rider, halo = spec.ground)
}

/** Spitze bei [tip], Richtung als Einheitsvektor. */
private fun DrawScope.arrowHead(tip: Offset, dx: Float, dy: Float, length: Float) {
    val base = Offset(tip.x - dx * length, tip.y - dy * length)
    val half = length * 0.95f
    val head = roundedPolygon(
        Radius.Sign.toPx(), listOf(tip, Offset(base.x - dy * half, base.y + dx * half), Offset(base.x + dy * half, base.y - dx * half)),
    )
    drawPath(head, Palette.Volt)
}

/** Neben der Route: Die Linie läuft ohne dich weiter. Ohne Pfeilspitze, denn eine Richtung ist nicht bekannt. */
fun Modifier.offRouteLine(): Modifier = drawBehind {
    val u = 1.dp.toPx()
    val x = laneX()
    val y = OFF_ROUTE_Y.toPx()
    // Genau drei ganze Striche zwischen Linie und Fahrer.
    val from = x + 13 * u
    val to = from + 44 * u
    segment(Segment.ROUTE, x, 0f, size.height)
    drawLine(
        Palette.Amber, Offset(from, y), Offset(to, y), even(Weight.Dashed),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10 * u, 7 * u)),
    )
    rider(to + 27 * u, y, 1.1f)
}

/** Angekommen: Die Linie schließt zum Meilenstein auf. Der Text daneben steht von Anfang an. */
@Composable
fun Modifier.arrivalLine(news: Boolean, goalY: Dp, scale: Float): Modifier {
    val drawn = remember { Animatable(if (news) 0f else 1f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, Motion.draw()) }
    return drawBehind {
        val x = laneX()
        val y = goalY.toPx()
        drawLine(Palette.Volt, Offset(x, size.height), Offset(x, lerp(size.height, y, drawn.value)), even(Weight.Route))
        milestone(x, y, scale, open = drawn.value < 0.85f)
    }
}

internal val OFF_ROUTE_Y = 40.dp
/** Mehr passt zwischen Spur und Bildschirmrand nicht, ohne die Pfeilspitze links abzuschneiden. */
private const val ROUNDABOUT_RADIUS = 25f
private const val ROUNDABOUT_WIDTH = 12f
private const val DIAGONAL = 0.7071f
