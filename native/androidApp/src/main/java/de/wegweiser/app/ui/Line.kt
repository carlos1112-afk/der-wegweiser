package de.wegweiser.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Durchgezogen = bekannt, gestrichelt = noch offen, stark = Route. */
enum class Segment { NONE, THIN, ROUTE, DASHED, FAINT }

enum class Node { NONE, RING, DISC, GOAL, GOAL_OPEN, PLUS, CHOSEN, OPTION, BLOCKED, RIDER, RIDER_UNKNOWN }

/** Abbiegung entlang der Route: Lage als Anteil der Strecke, Seite aus dem echten Manöver. */
data class Tick(val fraction: Float, val right: Boolean)

/**
 * Zeichnet das Stück der Linie, das zu dieser Zeile gehört. Ohne Abstand gestapelte Zeilen
 * ergeben eine durchgehende Linie; [nodeY] ist die Lage des Knotens (Standard: Zeilenmitte).
 */
fun Modifier.line(
    above: Segment,
    below: Segment = above,
    node: Node = Node.NONE,
    nodeY: Dp = Dp.Unspecified,
): Modifier = this then LineElement(above, below, node, nodeY)

private data class LineElement(val above: Segment, val below: Segment, val node: Node, val nodeY: Dp) : ModifierNodeElement<LineNode>() {
    override fun create() = LineNode(this)
    override fun update(node: LineNode) {
        node.spec = this
        node.invalidateDraw()
    }
}

private class LineNode(var spec: LineElement) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode {
    private var toEnd = 0f

    /** Striche vom Ende der Spalte her gezählt: So laufen sie über die Zeilen hinweg gleichmäßig weiter. */
    override fun onPlaced(coordinates: LayoutCoordinates) {
        val now = (coordinates.parentLayoutCoordinates?.size?.height ?: 0) - coordinates.positionInParent().y
        if (now != toEnd) {
            toEnd = now
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val (above, below, node, nodeY) = spec
        val x = laneX()
        val y = (if (nodeY == Dp.Unspecified) size.height / 2 else nodeY.toPx()).roundToInt().toFloat()
        val period = (DASH + GAP).toPx()
        segment(above, x, 0f, y, -toEnd / period)
        segment(below, x, y, size.height, (y - toEnd) / period)
        // Beginnt oder endet die Linie ohne Knoten, dann rund wie die Schrift.
        if (node == Node.NONE && (above == Segment.NONE) != (below == Segment.NONE)) {
            val kind = if (above == Segment.NONE) below else above
            if (kind == Segment.THIN || kind == Segment.ROUTE) drawCircle(Palette.Volt, widthOf(kind) / 2, Offset(x, y))
        }
        // Wird die Route ohne Knoten dünn, endet sie ebenso rund statt als Stufe.
        if (node == Node.NONE && setOf(above, below) == setOf(Segment.ROUTE, Segment.THIN)) drawCircle(Palette.Volt, widthOf(Segment.ROUTE) / 2, Offset(x, y))
        node(node, x, y)
        drawContent()
    }
}

/** Ganze Pixel und gerade Breiten: So bleiben die Kanten der Linie bei jeder Pixeldichte scharf. */
internal fun DrawScope.laneX(): Float = LINE_X.toPx().roundToInt().toFloat()

internal fun DrawScope.even(width: Dp): Float = ((width.toPx() / 2).roundToInt().coerceAtLeast(1) * 2).toFloat()

private fun DrawScope.widthOf(kind: Segment): Float = even(
    when (kind) {
        Segment.ROUTE -> Weight.Route
        Segment.DASHED -> Weight.Dashed
        else -> Weight.Thin
    },
)

internal fun DrawScope.segment(kind: Segment, x: Float, from: Float, to: Float, phase: Float = 0f) {
    if (kind == Segment.NONE || to <= from) return
    val dash = if (kind == Segment.DASHED || kind == Segment.FAINT) {
        PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), GAP.toPx()), phase * (DASH + GAP).toPx())
    } else {
        null
    }
    drawLine(if (kind == Segment.FAINT) Palette.Edge else Palette.Volt, Offset(x, from), Offset(x, to), widthOf(kind), pathEffect = dash)
}

/** Abbiegungen als Striche zwischen Start ([startY]) und Ziel ([goalY]), bis zum gezeichneten Anteil [drawn]. */
internal fun DrawScope.ticks(ticks: List<Tick>, x: Float, startY: Float, goalY: Float, drawn: Float) {
    val last = floatArrayOf(Float.NaN, Float.NaN)
    ticks.forEach { t ->
        val side = if (t.right) 1 else 0
        val y = (startY + (goalY - startY) * t.fraction.coerceIn(0f, 1f)).roundToInt().toFloat()
        // Hinter einem Knoten oder dichter als ein Strich breit ist, wären es keine lesbaren Striche mehr.
        val hidden = y - goalY < 26.dp.toPx() || startY - y < 18.dp.toPx() || abs(y - last[side]) < 7.dp.toPx()
        if (t.fraction > drawn || hidden) return@forEach
        last[side] = y
        drawLine(Palette.Volt, Offset(x, y), Offset(x + (if (t.right) 16 else -16).dp.toPx(), y), even(Weight.Thin), StrokeCap.Round)
    }
}

internal fun DrawScope.node(node: Node, x: Float, y: Float) {
    val center = Offset(x, y)
    fun ring(r: Dp, color: Color = Palette.Volt) {
        drawCircle(Palette.Ink, r.toPx(), center)
        drawCircle(color, r.toPx(), center, style = Stroke(even(Weight.Thin)))
    }
    when (node) {
        Node.NONE -> Unit
        Node.RING -> ring(10.dp)
        Node.DISC -> {
            drawCircle(Palette.Ink, 15.dp.toPx(), center)
            drawCircle(Palette.Volt, 10.dp.toPx(), center)
        }
        Node.GOAL -> milestone(x, y)
        Node.GOAL_OPEN -> milestone(x, y, open = true)
        Node.PLUS -> {
            ring(12.dp)
            val a = 5.dp.toPx()
            drawLine(Palette.Volt, Offset(x - a, y), Offset(x + a, y), 2.5.dp.toPx(), StrokeCap.Round)
            drawLine(Palette.Volt, Offset(x, y - a), Offset(x, y + a), 2.5.dp.toPx(), StrokeCap.Round)
        }
        Node.CHOSEN -> {
            drawCircle(Palette.Ink, 18.dp.toPx(), center)
            drawCircle(Palette.Volt, 13.dp.toPx(), center)
            val u = 1.dp.toPx()
            val check = Path().apply { moveTo(x - 5.5f * u, y + 0.5f * u); lineTo(x - 1.5f * u, y + 4.5f * u); lineTo(x + 6 * u, y - 4 * u) }
            drawPath(check, Palette.Ink, style = Stroke(3 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Node.OPTION -> {
            drawCircle(Palette.Ink, 18.dp.toPx(), center)
            drawCircle(Palette.Edge, 11.5.dp.toPx(), center, style = Stroke(3.dp.toPx()))
        }
        Node.BLOCKED -> {
            drawCircle(Palette.Ink, 19.dp.toPx(), center)
            ring(13.dp, Palette.Amber)
            val d = 6.dp.toPx()
            drawLine(Palette.Amber, Offset(x - d, y), Offset(x + d, y), even(Weight.Thin), StrokeCap.Round)
        }
        Node.RIDER -> rider(x, y, 1f)
        Node.RIDER_UNKNOWN -> rider(x, y, 1f, known = false)
    }
}

/** Meilenstein = Ziel. [open]: Es gibt noch kein Ziel oder keinen Weg dorthin. */
internal fun DrawScope.milestone(x: Float, y: Float, scale: Float = 1f, open: Boolean = false) {
    val u = 1.dp.toPx() * scale
    val stone = roundedPolygon(
        3 * u, listOf(Offset(x - 15 * u, y - 20 * u), Offset(x + 15 * u, y - 20 * u), Offset(x + 15 * u, y + 5 * u), Offset(x, y + 18 * u), Offset(x - 15 * u, y + 5 * u)),
    )
    drawPath(stone, Palette.Ink, style = Stroke(8 * u, join = StrokeJoin.Round))
    if (open) {
        val inner = roundedPolygon(
            2 * u, listOf(Offset(x - 13 * u, y - 18 * u), Offset(x + 13 * u, y - 18 * u), Offset(x + 13 * u, y + 4 * u), Offset(x, y + 15.3f * u), Offset(x - 13 * u, y + 4 * u)),
        )
        drawPath(inner, Palette.Ink)
        drawPath(inner, Palette.Volt, style = Stroke(4 * u, join = StrokeJoin.Round))
    } else {
        drawPath(stone, Palette.Volt)
        drawCircle(Palette.Ink, 5 * u, Offset(x, y - 6 * u))
    }
}

/** Pfeilspitze = du. Ohne GPS nur als gestrichelter Umriss. */
internal fun DrawScope.rider(x: Float, y: Float, scale: Float, known: Boolean = true, halo: Color = Palette.Ink) {
    val u = 1.dp.toPx() * scale
    val arrow = roundedPolygon(2.5f * u, listOf(Offset(x, y - 21 * u), Offset(x + 16.5f * u, y + 16 * u), Offset(x, y + 8 * u), Offset(x - 16.5f * u, y + 16 * u)))
    drawPath(arrow, halo, style = Stroke(9 * u, join = StrokeJoin.Round))
    if (known) {
        drawPath(arrow, Palette.Paper)
    } else {
        drawPath(arrow, Palette.Ink)
        drawPath(arrow, Palette.Paper, style = Stroke(3 * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7 * u, 5 * u))))
    }
}

/** Geschlossenes Vieleck mit weichen Ecken. */
internal fun roundedPolygon(radius: Float, p: List<Offset>): Path = Path().apply {
    p.indices.forEach { i ->
        val corner = p[i]
        val before = corner.towards(p[(i + p.size - 1) % p.size], radius)
        val after = corner.towards(p[(i + 1) % p.size], radius)
        if (i == 0) moveTo(before.x, before.y) else lineTo(before.x, before.y)
        quadraticTo(corner.x, corner.y, after.x, after.y)
    }
    close()
}

private fun Offset.towards(other: Offset, distance: Float): Offset {
    val length = hypot(other.x - x, other.y - y).coerceAtLeast(1f)
    return this + (other - this) * (distance / length).coerceAtMost(0.5f)
}

private val DASH = 12.dp
private val GAP = 10.dp
