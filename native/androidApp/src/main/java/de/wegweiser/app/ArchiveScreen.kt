package de.wegweiser.app

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.wegweiser.app.planning.RouteTileMap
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
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.PressIndication
import de.wegweiser.app.ui.Question
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.StretchMiddle
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Tab
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.announced
import der.wegweiser.georouter.archive.TrackSummary
import der.wegweiser.georouter.archive.trackPath
import der.wegweiser.georouter.contracts.Coordinate

/** Archiv: die zurückgelegte Linie, nach Tagen gegliedert. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveScreen(onTab: (Tab) -> Unit, onRide: (String) -> Unit, scroll: ScrollState = rememberScrollState()) {
    val rides = rideLog.rides
    val now = System.currentTimeMillis()
    val empty = rides?.isEmpty() == true
    val dock: @Composable ColumnScope.() -> Unit = { Arm("Route planen", { onTab(Tab.PLAN) }, above = Segment.FAINT) }
    LineScreen(dock = dock.takeIf { empty }, scroll = scroll) {
        ScreenHeader("Archiv")
        if (rideLog.failed) LineRow(Segment.NONE) { NotSaved(Modifier.padding(vertical = Space.M)) }
        if (rides == null) LineRow(Segment.NONE) { Note("Fahrten werden geladen", Modifier.padding(top = Space.S)) }
        if (empty) {
            LineRow(Segment.NONE, below = Segment.FAINT, node = Node.RING, nodeY = 24.dp) {
                Strong("Noch nichts gespeichert", Modifier.padding(top = 10.dp), size = Type.Title)
                Note(if (AppConfig.keepRides) "Jede beendete Fahrt ab 50 m erscheint hier." else "Das Speichern ist in den Einstellungen ausgeschaltet.")
            }
        }
        var first = true
        rides.orEmpty().groupBy { Format.day(it.summary.startedAtMs, now) }.forEach { (day, items) ->
            LineRow(if (first) Segment.NONE else Segment.THIN) {
                Note(day, Modifier.semantics { heading() }.padding(top = if (first) Space.S else Space.XL, bottom = Space.XS))
            }
            items.forEach { ride ->
                LineRow(if (first) Segment.NONE else Segment.THIN, Modifier.opens { onRide(ride.id) }, below = Segment.THIN, node = Node.DISC, minHeight = 76.dp) {
                    // Abstand zur nächsten Fahrt, auch wenn das Ziel unter die Zahl rutscht.
                    FlowRow(Modifier.padding(vertical = Space.S), horizontalArrangement = Arrangement.spacedBy(Space.L)) {
                        // Gleich breite Spalte, damit die Ziele untereinander stehen.
                        BigValue(Format.distance(ride.summary.distanceM), Digits.Small, Modifier.widthIn(min = 108.dp).align(Alignment.CenterVertically), live = true)
                        Column(Modifier.align(Alignment.CenterVertically).padding(vertical = Space.XS)) {
                            Strong(ride.title)
                            Note("${Format.time(ride.summary.startedAtMs)} Uhr, ${ride.summary.duration()}")
                        }
                    }
                }
                first = false
            }
        }
        LineRow(if (empty) Segment.FAINT else Segment.THIN, Modifier.weight(1f)) { Gap(Space.XL) }
        if (!empty) LineRow(Segment.THIN) { Note("Nur auf diesem Gerät", Modifier.padding(bottom = Space.L)) }
    }
}

internal fun TrackSummary.duration(): String = Format.duration(durationMs / 1000.0)

/** Ganze Zeile antippbar; TalkBack liest sie als ein Element. */
@Composable
internal fun Modifier.opens(onClick: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = PressIndication(RectangleShape, onVolt = false), role = Role.Button, onClick = onClick)

@Composable
internal fun NotSaved(modifier: Modifier = Modifier) =
    Strong("Die letzte Fahrt ließ sich nicht speichern. Prüf den freien Speicher.", modifier.announced(), color = Palette.Amber)

/** Eine gespeicherte Fahrt mit dem wirklich gefahrenen Weg. */
@Composable
fun RideScreen(id: String, onBack: () -> Unit) {
    val ride = rideLog.rides?.find { it.id == id }
    // null, solange geladen wird; leer, wenn der Weg nicht lesbar ist.
    val path by produceState<List<Coordinate>?>(null, id) { value = rideLog.load(id)?.track?.let(::trackPath).orEmpty() }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(false) }
    // Fest unter der Seite: Die Antworten sind immer zu sehen, und „Behalten“ liegt dort, wo eben noch „Löschen“ war.
    val dock: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(Space.L)) {
            if (confirm) {
                Question("Fahrt wirklich löschen?", "Ja, löschen", { deleted = true; rideLog.delete(id); onBack() }, "Behalten", { confirm = false }, stacked = true)
            } else {
                OutlineAction("Fahrt löschen", { confirm = true }, Modifier.fillMaxWidth(), minHeight = Touch.Main)
            }
        }
    }
    LineScreen(tabs = false, dock = dock.takeIf { ride != null }) {
        if (ride == null) {
            ScreenHeader("Fahrt", line = Segment.THIN, onBack = onBack)
            LineRow(Segment.THIN, below = Segment.FAINT, node = Node.RING, nodeY = 36.dp) {
                // Beim Schließen nach dem Löschen und beim Laden nichts behaupten.
                if (rideLog.rides == null) Note("Fahrt wird geladen", Modifier.padding(top = Space.XL))
                else if (!deleted) Strong("Diese Fahrt gibt es nicht mehr", Modifier.padding(top = Space.XL), size = Type.Title)
            }
            LineRow(Segment.FAINT, Modifier.weight(1f))
            return@LineScreen
        }
        StretchMiddle(
            top = {
                ScreenHeader("Fahrt", line = Segment.THIN, onBack = onBack)
                LineRow(Segment.THIN, below = Segment.NONE, node = Node.DISC, nodeY = 28.dp) {
                    Strong(ride.title, Modifier.padding(top = Space.L), size = Type.Title)
                    BigValue(Format.distance(ride.summary.distanceM), Digits.Aside, Modifier.padding(top = Space.L, bottom = Space.L))
                    Body("${ride.summary.duration()} mit Pausen")
                    val day = Format.day(ride.summary.startedAtMs, System.currentTimeMillis())
                    Note("$day, ${Format.time(ride.summary.startedAtMs)} bis ${Format.time(ride.summary.endedAtMs)} Uhr", Modifier.padding(bottom = Space.L))
                }
            },
            middle = {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val height = with(LocalDensity.current) { constraints.minHeight.toDp() }.coerceAtLeast(MIN_MAP)
                    val way = path
                    when {
                        way == null -> Gap(height)
                        way.size < 2 -> LineRow(Segment.NONE, Modifier.height(height)) { Note("Der gefahrene Weg ist nicht lesbar.") }
                        else -> RouteTileMap(way, Modifier.fillMaxWidth().height(height), showGoal = false)
                    }
                }
            },
            bottom = {},
        )
    }
}

private val MIN_MAP = 240.dp
