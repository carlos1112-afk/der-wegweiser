package de.wegweiser.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp as mix

/**
 * Grundgerüst: scrollender Inhalt an der Linie. [dock] steht fest darunter, damit die Hauptaktion nie
 * aus dem Bild rutscht. [tabs] lässt Platz für die Bereichsleiste, die über allen Seiten liegen bleibt.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineScreen(
    tabs: Boolean = true,
    dock: (@Composable ColumnScope.() -> Unit)? = null,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val bar = if (tabs) LocalTabBarHeight.current else 0
    val frame = Modifier.fillMaxSize().background(Palette.Ink).windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = bar)))
    val page: @Composable (Modifier) -> Unit = {
        BoxWithConstraints(it.fillMaxWidth().moreBelow(scroll)) {
            val fullHeight = maxHeight
            CompositionLocalProvider(LocalPageHeight provides fullHeight) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = fullHeight), content = content)
            }
        }
    }
    if (isCompactHeight()) {
        // Im Querformat steht die Hauptaktion daneben: Darunter bliebe vom Inhalt kaum etwas zu sehen.
        Row(frame, verticalAlignment = Alignment.Bottom) {
            page(Modifier.weight(1f).widthIn(max = PAGE_WIDTH).fillMaxHeight())
            // Solange getippt wird, gehört der Platz den Feldern; „Fertig“ löst dasselbe aus.
            if (dock != null && !WindowInsets.isImeVisible) {
                CompositionLocalProvider(LocalBesideLine provides true) {
                    // Von unten her: Bei großer Schrift bleibt die Hauptaktion sichtbar, der Rest lässt sich heranholen.
                    Column(Modifier.width(SIDE_DOCK).verticalScroll(rememberScrollState(), reverseScrolling = true), content = dock)
                }
            }
        }
    } else {
        Column(frame) {
            page(Modifier.weight(1f).widthIn(max = PAGE_WIDTH))
            if (dock != null) Column(Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth(), content = dock)
        }
    }
}

/** true neben statt an der Linie: Dort wird keine gezeichnet und kein Platz für sie gelassen. */
private val LocalBesideLine = compositionLocalOf { false }
private val SIDE_DOCK = 292.dp

/** Querformat auf dem Telefon: Höhe ist knapp. */
@Composable
internal fun isCompactHeight(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/** Haarlinie, wo unter dem Rand noch Inhalt folgt; rechts neben der Spur, damit die Linie durchläuft. */
private fun Modifier.moreBelow(scroll: ScrollState): Modifier = drawWithContent {
    drawContent()
    if (scroll.canScrollForward) {
        val y = size.height - Weight.Hair.toPx() / 2
        drawLine(Palette.Edge, Offset(CONTENT_START.toPx(), y), Offset(size.width - CONTENT_END.toPx(), y), Weight.Hair.toPx())
    }
}

private val LocalPageHeight = compositionLocalOf { 0.dp }

/**
 * Füllt die Seite, indem nur [middle] (genau ein Element) wächst. Anders als mit `weight` in einer
 * scrollenden Spalte behält die Mitte mindestens ihre eigene Höhe, statt auf kleinen Displays zu verschwinden.
 */
@Composable
fun StretchMiddle(
    top: @Composable ColumnScope.() -> Unit,
    middle: @Composable () -> Unit,
    bottom: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val pageHeight = LocalPageHeight.current
    Layout({ Column(content = top); middle(); Column(content = bottom) }, modifier) { parts, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val head = parts[0].measure(loose)
        val foot = parts[2].measure(loose)
        val rest = (pageHeight.roundToPx() - head.height - foot.height).coerceAtLeast(0)
        val body = parts[1].measure(loose.copy(minHeight = rest))
        layout(constraints.maxWidth, head.height + body.height + foot.height) {
            head.place(0, 0)
            body.place(0, head.height)
            foot.place(0, head.height + body.height)
        }
    }
}

/** Eine Zeile mit ihrem Stück Linie links. */
@Composable
fun LineRow(
    above: Segment,
    modifier: Modifier = Modifier,
    below: Segment = above,
    node: Node = Node.NONE,
    nodeY: Dp = Dp.Unspecified,
    minHeight: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val beside = LocalBesideLine.current
    Column(
        modifier.fillMaxWidth().then(if (beside) Modifier else Modifier.line(above, below, node, nodeY)).heightIn(min = minHeight)
            .padding(start = if (beside) Space.L else CONTENT_START, end = CONTENT_END),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/** Was am Seitenende folgt: Im Querformat fehlt dort der Arm, der den Wechsel zur dünnen Linie der Leiste verdeckt. */
@Composable
internal fun pageEnd(way: Segment): Segment = if (way == Segment.ROUTE && isCompactHeight()) Segment.THIN else way

@Composable
fun ScreenHeader(title: String, line: Segment = Segment.NONE, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().heightIn(min = if (LocalConfiguration.current.screenHeightDp < 700) 52.dp else 64.dp)) {
        if (onBack != null) {
            // Die Linie beginnt erst unter dem Pfeil, nicht in ihm.
            Spacer(Modifier.matchParentSize().padding(top = 52.dp).line(line))
            IconAction(WegweiserIcons.Back, "Zurück", onBack, Modifier.align(Alignment.CenterStart).padding(start = LINE_X - 24.dp))
        }
        Row(
            Modifier.fillMaxWidth().align(Alignment.Center).padding(start = CONTENT_START, end = CONTENT_END - 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Heading(title, Modifier.weight(1f), size = Type.Page)
            trailing()
        }
    }
}

private val Control = RoundedCornerShape(Radius.Control)

@Composable
fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = Touch.Base, enabled: Boolean = true) {
    Box(modifier.size(size).press(Control, enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(28.dp), tint = if (enabled) Palette.Paper else Palette.Muted)
    }
}

/** Volle Fläche ohne Spitze: Beim Fahren zeigt nur der Abbiegepfeil in eine Richtung. */
@Composable
fun PrimaryAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.heightIn(min = Touch.Main).press(Control, onVolt = enabled, enabled = enabled, onClick = onClick)
            .background(if (enabled) Palette.Volt else Palette.Rule).padding(horizontal = Space.M, vertical = Space.S),
        contentAlignment = Alignment.Center,
    ) { ActionText(text, if (enabled) Palette.Ink else Palette.Paper, TextAlign.Center) }
}

/** Wegweiser-Arm: die eine Hauptaktion eines Screens, hängt an der Linie wie am Pfosten. */
@Composable
fun Arm(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    above: Segment = Segment.THIN,
    below: Segment = Segment.THIN,
) {
    val beside = LocalBesideLine.current
    Box(
        modifier.fillMaxWidth().then(if (beside) Modifier else Modifier.line(above, below))
            .padding(start = if (beside) Space.L else CONTENT_END, end = Space.L, top = Space.M, bottom = Space.M),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Touch.Main).press(ArmShape, onVolt = enabled, enabled = enabled, onClick = onClick)
                .background(if (enabled) Palette.Volt else Palette.Rule).padding(start = if (beside) Space.XL else CONTENT_START - CONTENT_END, end = 44.dp, top = Space.S, bottom = Space.S),
            verticalAlignment = Alignment.CenterVertically,
        ) { ActionText(text, if (enabled) Palette.Ink else Palette.Paper) }
    }
}

@Composable
private fun ActionText(text: String, color: Color, align: TextAlign = TextAlign.Start) =
    Text(text, color = color, textAlign = align, fontSize = Type.Title, fontWeight = FontWeight.Bold, lineHeight = 1.15.em, style = LocalTextStyle.current.copy(hyphens = hyphensFor(text, Type.Title, 192.dp)))

private object ArmShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val tip = 28.dp.toPx()
        Outline.Generic(
            roundedPolygon(
                Radius.Sign.toPx(), listOf(Offset.Zero, Offset(size.width - tip, 0f), Offset(size.width, size.height / 2),
                Offset(size.width - tip, size.height), Offset(0f, size.height)),
            ),
        )
    }
}

@Composable
fun OutlineAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    background: Color = Color.Transparent,
    minHeight: Dp = Touch.Base,
) {
    val color = if (enabled) Palette.Paper else Palette.Muted
    Row(
        modifier.heightIn(min = minHeight).press(Control, enabled = enabled, onClick = onClick).background(background)
            .border(Weight.Frame, if (enabled) Palette.Edge else Palette.Rule, Control)
            .padding(start = if (icon == null) Space.L else Space.M, end = Space.L, top = Space.S, bottom = Space.S),
        horizontalArrangement = Arrangement.spacedBy(Space.S, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = color)
        Text(text, color = color, fontWeight = FontWeight.Bold, lineHeight = 1.15.em, textAlign = TextAlign.Center)
    }
}

/**
 * Rückfrage vor dem Ende einer Fahrt. „Weiterfahren“ liegt dort, wo eben noch „Beenden“ war:
 * Ein doppelter Tipp auf holpriger Strecke beendet so nichts.
 */
@Composable
fun EndQuestion(onKeep: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier, stacked: Boolean = false) =
    Question("Fahrt wirklich beenden?", "Ja, beenden", onEnd, "Weiterfahren", onKeep, modifier, stacked)

/** Rückfrage vor etwas Unumkehrbarem; hervorgehoben ist, was nichts verliert. [stacked] nach einem Auslöser in voller Breite. */
@Composable
fun Question(title: String, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit, modifier: Modifier = Modifier, stacked: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.M)) {
        Strong(title, Modifier.announced(), size = Type.Title)
        // Nebeneinander bräche die Antwort bei großer Schrift mitten im Wort um.
        BoxWithConstraints {
            if (stacked || maxWidth < 312.dp * LocalDensity.current.fontScale) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.M)) {
                    OutlineAction(yes, onYes, Modifier.fillMaxWidth(), minHeight = Touch.Main)
                    PrimaryAction(no, onNo, Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.M)) {
                    OutlineAction(yes, onYes, Modifier.weight(1f), minHeight = Touch.Main)
                    PrimaryAction(no, onNo, Modifier.weight(1.15f))
                }
            }
        }
    }
}

/** TalkBack liest diesen Text vor, sobald er erscheint oder sich ändert. */
fun Modifier.announced(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

/** Werkzeugzeile mit Symbol, Titel und aktuellem Zustand; [active], solange das Werkzeug wirklich arbeitet. */
@Composable
fun ToolRow(icon: ImageVector, title: String, state: String, onClick: () -> Unit, active: Boolean = false, line: Segment = Segment.THIN, below: Segment = line) {
    val tint by animateColorAsState(if (active) Palette.Volt else Palette.Paper, Motion.calm(), label = "Symbol")
    Box(Modifier.fillMaxWidth().line(line, below).padding(start = CONTENT_START - Space.S, end = CONTENT_END - Space.S)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Touch.Main).press(Control, onClick = onClick).padding(Space.S),
            horizontalArrangement = Arrangement.spacedBy(Space.L),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(26.dp), tint = tint)
            Column(Modifier.weight(1f)) { Strong(title); Note(state, Modifier.announced()) }
        }
    }
}

/** Schalter als Stück Linie: an = durchgezogen, aus = nur der Ring. */
@Composable
fun LineSwitch(on: Boolean) {
    val at by animateFloatAsState(if (on) 1f else 0f, Motion.calm(), label = "Schalter")
    Canvas(Modifier.size(52.dp, 28.dp)) {
        val r = 11.dp.toPx()
        val y = size.height / 2
        val left = 14.dp.toPx()
        val knob = Offset(mix(left, size.width - left, at), y)
        val color = lerp(Palette.Edge, Palette.Volt, at)
        drawLine(Palette.Edge, Offset(left, y), Offset(size.width - left + r, y), even(Weight.Thin))
        if (at > 0f) drawLine(Palette.Volt, Offset(left - r, y), Offset(knob.x, y), even(Weight.Route))
        drawCircle(Palette.Ink, r + 2.dp.toPx(), knob)
        drawCircle(color, r, knob, style = Stroke(mix(3f, 5f, at).dp.toPx()))
    }
}

/** Laufende Striche, solange wirklich gearbeitet wird. */
@Composable
fun movingDashes(): State<Float> = rememberInfiniteTransition(label = "Linie").animateFloat(
    0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "Striche",
)

@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))
