package de.wegweiser.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** Hauptbereiche der App; die Linie führt jeweils in den aktiven Bereich. */
enum class Tab(val label: String, val icon: ImageVector) {
    START("Start", WegweiserIcons.Start),
    PLAN("Planen", WegweiserIcons.Plan),
    RIDE("Fahren", WegweiserIcons.Ride),
    ARCHIVE("Archiv", WegweiserIcons.Archive),
}

/** Höhe der Bereichsleiste in Pixeln einschließlich Systemleiste. */
internal val LocalTabBarHeight = compositionLocalOf { 0 }

/**
 * Hält die Bereichsleiste über allen Seiten, damit die Linie beim Wechsel zum nächsten Bereich gleitet,
 * statt mit der Seite zu verschwinden. [active] = null: Seite ohne Leiste.
 */
@Composable
fun Shell(active: Tab?, riding: Boolean, onTab: (Tab) -> Unit, page: @Composable () -> Unit) {
    val last = remember { object { var tab = Tab.START; var height = 0 } }
    if (active != null) last.tab = active
    SubcomposeLayout(Modifier.fillMaxSize().background(Palette.Ink)) { constraints ->
        val bar = subcompose("Leiste") {
            // Beim Losfahren sofort weg: Darunter liegt die Bedienung der Fahrt.
            AnimatedVisibility(active != null, enter = fadeIn(Motion.calm()), exit = if (riding) ExitTransition.None else fadeOut(Motion.calm())) {
                TabBar(active ?: last.tab, riding, onTab)
            }
        }.map { it.measure(constraints.copy(minHeight = 0)) }
        val height = bar.maxOfOrNull { it.height } ?: 0
        if (height > 0) last.height = height
        val content = subcompose("Seite") {
            CompositionLocalProvider(LocalTabBarHeight provides last.height) { Box(Modifier.fillMaxSize()) { page() } }
        }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            content.forEach { it.place(0, 0) }
            bar.forEach { it.place(0, constraints.maxHeight - it.height) }
        }
    }
}

@Composable
private fun TabBar(active: Tab, riding: Boolean, onTab: (Tab) -> Unit) {
    val at by animateFloatAsState(active.ordinal.toFloat(), Motion.calm(), label = "Bereich")
    val compact = isCompactHeight()
    // Ohne Tastatur-Abstand: Die Leiste bleibt unten, die Tastatur schiebt sich davor.
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    Layout(
        content = { Tab.entries.forEach { TabItem(it, it == active, riding && it == Tab.RIDE, compact, onTab) } },
        modifier = Modifier.fillMaxWidth().background(Palette.Ink).windowInsetsPadding(insets).selectableGroup().drawBehind {
            val step = if (compact) size.width / Tab.entries.size else (size.width - 2 * LINE_X.toPx()) / Tab.entries.lastIndex
            tabLine(LINE_X.toPx() + step * at, compact)
        },
    ) { items, constraints ->
        // Das erste Symbol liegt genau in der Spur der Linie. Hochkant folgen die übrigen bis zum Spiegelbild
        // rechts, im Querformat braucht jedes rechts neben sich Platz für seine Beschriftung.
        val lane = LINE_X.toPx()
        // Baut Android das Fenster neu auf, misst es kurz mit Breite 0; negativ würde die App abstürzen.
        val step = (if (compact) constraints.maxWidth / items.size.toFloat() else (constraints.maxWidth - 2 * lane) / items.lastIndex).coerceAtLeast(0f)
        val placed = items.mapIndexed { i, item ->
            val width = (if (!compact && (i == 0 || i == items.lastIndex)) minOf(2 * lane, step) else step).toInt()
            item.measure(Constraints.fixedWidth(width))
        }
        val height = placed.maxOf { it.height }
        layout(constraints.maxWidth, height) {
            placed.forEachIndexed { i, item -> item.place((if (compact) i * step else lane + i * step - item.width / 2f).toInt(), height - item.height) }
        }
    }
}

/** Die Linie kommt aus der Spur, biegt um und mündet in das Symbol bei [to]. */
private fun DrawScope.tabLine(to: Float, compact: Boolean) {
    val from = laneX()
    val width = even(Weight.Thin)
    val y = BEND_Y.toPx()
    val end = (if (compact) 14.dp else 22.dp).toPx()
    val r = minOf(12.dp.toPx(), (to - from) / 2)
    val path = Path().apply {
        moveTo(from, 0f)
        if (r > 1f) {
            lineTo(from, y - r.coerceAtMost(y))
            arcTo(Rect(from, y - 2 * r, from + 2 * r, y), 180f, -90f, false)
            lineTo(to - r, y)
            arcTo(Rect(to - 2 * r, y, to, y + 2 * r), -90f, 90f, false)
            lineTo(to, maxOf(end, y + r))
        } else {
            lineTo(from, end)
        }
    }
    drawPath(path, Palette.Volt, style = Stroke(width, cap = StrokeCap.Round))
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, running: Boolean, compact: Boolean, onTab: (Tab) -> Unit) {
    val tint by animateColorAsState(if (selected) Palette.Volt else if (running) Palette.Paper else Palette.Muted, Motion.calm(), label = "Symbol")
    val shape = RoundedCornerShape(Radius.Control)
    val modifier = Modifier.padding(top = 10.dp).fillMaxWidth()
        .selectable(selected, interactionSource = null, indication = PressIndication(shape, onVolt = false), role = Role.Tab) { onTab(tab) }
        .semantics { if (running) stateDescription = "Fahrt läuft" }
    val icon = @Composable { Icon(if (running) WegweiserIcons.RideRunning else tab.icon, null, Modifier.size(26.dp), tint = tint) }
    val label = @Composable {
        // Vier Wörter teilen sich die Breite: Die Beschriftung wächst nur so weit mit, wie sie ungekürzt passt.
        val scale = LocalDensity.current.fontScale
        Text(
            tab.label, color = if (selected) Palette.Paper else Palette.Muted, fontSize = Type.Label * (scale.coerceAtMost(1.3f) / scale), lineHeight = 1.2.em,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false,
        )
    }
    if (compact) {
        Row(modifier.heightIn(min = Touch.Base).padding(start = LINE_X - 13.dp, top = Space.XS), Arrangement.spacedBy(Space.S), Alignment.CenterVertically) { icon(); label() }
    } else {
        Column(modifier.heightIn(min = 64.dp).padding(top = Space.L, bottom = Space.S), Arrangement.spacedBy(Space.XS), Alignment.CenterHorizontally) { icon(); label() }
    }
}

private val BEND_Y = 12.dp
