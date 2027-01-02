package de.wegweiser.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.wegweiser.app.ui.Arm
import de.wegweiser.app.ui.BigValue
import de.wegweiser.app.ui.Body
import de.wegweiser.app.ui.Digits
import de.wegweiser.app.ui.Format
import de.wegweiser.app.ui.Gap
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Tab
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import der.wegweiser.georouter.archive.ArchiveEntry
import der.wegweiser.georouter.archive.ArchiveType
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.archive.initRouteArchive
import der.wegweiser.georouter.archive.platformArchiveStore

/** Einträge aus dem lokalen Archiv, neueste zuerst; null, solange geladen wird. */
@Composable
internal fun rememberArchive(): List<ArchiveEntry>? {
    val context = LocalContext.current
    return produceState<List<ArchiveEntry>?>(null) {
        initRouteArchive(context)
        val archive = FileRouteArchive(platformArchiveStore()) { System.currentTimeMillis() }
        value = (archive.list(ArchiveType.PLANNED_ROUTE) + archive.list(ArchiveType.RIDE)).sortedByDescending { it.savedAtMs }
    }.value
}

/** Archiv: die zurückgelegte Linie, nach Tagen gegliedert. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveScreen(onTab: (Tab) -> Unit) {
    val entries = rememberArchive()
    val now = System.currentTimeMillis()
    val empty = entries?.isEmpty() == true
    val dock: @Composable ColumnScope.() -> Unit = { Arm("Route planen", { onTab(Tab.PLAN) }, above = Segment.FAINT) }
    LineScreen(dock = dock.takeIf { empty }) {
        ScreenHeader("Archiv")
        if (empty) {
            LineRow(Segment.NONE, below = Segment.FAINT, node = Node.RING, nodeY = 24.dp) {
                Strong("Noch nichts gespeichert", Modifier.padding(top = 10.dp), size = Type.Title)
                Note("Die App speichert Fahrten und Routen noch nicht automatisch.")
            }
        }
        var first = true
        entries.orEmpty().groupBy { Format.day(it.savedAtMs, now) }.forEach { (day, items) ->
            LineRow(if (first) Segment.NONE else Segment.THIN) {
                Note(day, Modifier.semantics { heading() }.padding(top = if (first) Space.S else Space.XL, bottom = Space.XS))
            }
            items.forEach { entry ->
                LineRow(
                    if (first) Segment.NONE else Segment.THIN, Modifier.semantics(mergeDescendants = true) {},
                    below = Segment.THIN, node = entry.type.node(), minHeight = Touch.Ride,
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.L)) {
                        BigValue(Format.time(entry.savedAtMs), Digits.Small, Modifier.align(Alignment.CenterVertically), live = true)
                        Body(entry.type.title(), Modifier.align(Alignment.CenterVertically))
                    }
                }
                first = false
            }
        }
        LineRow(if (empty) Segment.FAINT else Segment.THIN, Modifier.weight(1f)) { Gap(Space.XL) }
        if (!empty) LineRow(Segment.THIN) { Note("Nur auf diesem Gerät", Modifier.padding(bottom = Space.L)) }
    }
}
