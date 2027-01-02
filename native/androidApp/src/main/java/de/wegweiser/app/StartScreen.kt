package de.wegweiser.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import de.wegweiser.app.device.AndroidBlePort
import de.wegweiser.app.device.AndroidSpeechPort
import de.wegweiser.app.planning.Cue
import de.wegweiser.app.planning.PlannerModel
import de.wegweiser.app.planning.RideHint
import de.wegweiser.app.planning.feel
import de.wegweiser.app.planning.rememberFixStale
import de.wegweiser.app.planning.rideHint
import de.wegweiser.app.ui.Arm
import de.wegweiser.app.ui.BigValue
import de.wegweiser.app.ui.Body
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.CONTENT_START
import de.wegweiser.app.ui.Digits
import de.wegweiser.app.ui.EndQuestion
import de.wegweiser.app.ui.FIRST_NODE_Y
import de.wegweiser.app.ui.Format
import de.wegweiser.app.ui.Gap
import de.wegweiser.app.ui.Heading
import de.wegweiser.app.ui.IconAction
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.Radius
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Tab
import de.wegweiser.app.ui.ToolRow
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.WegweiserIcons
import de.wegweiser.app.ui.line
import de.wegweiser.app.ui.pageEnd
import de.wegweiser.app.ui.press
import de.wegweiser.core.device.BleDeviceKind
import de.wegweiser.core.device.SpeechResult
import de.wegweiser.core.speech.SpeechAction
import de.wegweiser.core.speech.SpeechCommandDispatcher
import der.wegweiser.georouter.archive.ArchiveType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Start: oben, was kommt, in der Mitte die laufende Fahrt, darunter, was war. */
@Composable
fun StartScreen(
    onTab: (Tab) -> Unit,
    onRide: (String) -> Unit,
    onSettings: () -> Unit,
    requestPermissions: (Array<String>, (Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val session = RideState.session?.takeIf { RideState.isNavigating }
    val stale = rememberFixStale()
    val hint = rideHint(RideState.progress, RideState.offRoute, stale)
    val arrived = session != null && hint == RideHint.Arrived
    val archive = rememberArchive()
    var speech by remember { mutableStateOf("Sag „Navigation starten“ oder „Wie weit noch“") }
    var bike by remember { mutableStateOf("Noch nicht gesucht") }
    var confirmEnd by remember(session) { mutableStateOf(false) }
    var listening by remember { mutableStateOf<Job?>(null) }
    var search by remember { mutableStateOf<Job?>(null) }

    val listen: () -> Unit = {
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO)) { granted ->
            if (!granted) {
                speech = "Mikrofon nicht erlaubt"
            } else if (listening?.isActive != true) {
                listening = scope.launch {
                    speech = LISTENING
                    val result = AndroidSpeechPort(context).listenOnce()
                    val heard = (result as? SpeechResult.Heard)?.text
                    val active = RideState.session
                    speech = when (heard?.let(SpeechCommandDispatcher::dispatch)) {
                        null -> if ((result as? SpeechResult.Unavailable)?.reason == "recognizer_not_available") {
                            "Spracherkennung auf diesem Gerät nicht verfügbar"
                        } else {
                            "Nichts verstanden. Tippe und sprich noch einmal."
                        }
                        SpeechAction.Start -> {
                            if (active != null) onRide(active.session.sessionId) else onTab(Tab.PLAN)
                            "Starten"
                        }
                        SpeechAction.Stop -> if (active != null) {
                            RideState.stopNavigation(context)
                            "Fahrt beendet"
                        } else {
                            "Keine laufende Fahrt"
                        }
                        SpeechAction.Status -> when {
                            "akku" in heard.lowercase() -> "Akkustand unbekannt"
                            active != null -> if (arrived) "Ziel erreicht" else RideState.remainingSentence(stale)
                            else -> "Keine laufende Fahrt"
                        }
                        SpeechAction.ZoomIn, SpeechAction.ZoomOut -> "Zoomen geht auf der Karte mit zwei Fingern"
                        else -> "Nicht verstanden: „$heard“"
                    }
                }
            }
        }
    }
    val searchBike: () -> Unit = {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        requestPermissions(permissions) { granted ->
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            when {
                !granted -> bike = "Bluetooth nicht erlaubt"
                adapter?.isEnabled != true -> bike = "Bluetooth ist ausgeschaltet"
                else -> {
                    search?.cancel()
                    search = scope.launch {
                        bike = SEARCHING
                        // Erkannt wird nur am Namen oder Dienst, daher „möglich“.
                        val scan = AndroidBlePort(context).scan {
                            if (it.kind == BleDeviceKind.bike_motor) bike = "Mögliches E-Bike: ${it.name ?: it.address}"
                        }
                        try {
                            delay(BIKE_SEARCH_MS)
                        } finally {
                            scan.close()
                        }
                        if (bike == SEARCHING) bike = "Kein E-Bike gefunden"
                    }
                }
            }
        }
    }

    val ready = PlannerModel.coordinator?.state?.collectAsState()?.value?.let(PlannerModel::readyRoute)
    // Durchgezogen nur, was es schon gibt: Ohne Route ist der Weg zum Ziel noch offen.
    val way = if (session != null || ready != null) Segment.ROUTE else Segment.FAINT
    LineScreen(
        dock = {
            when {
                confirmEnd && session != null -> LineRow(way, below = Segment.THIN, nodeY = Space.L) {
                    EndQuestion({ confirmEnd = false }, { confirmEnd = false; RideState.stopNavigation(context) }, Modifier.padding(vertical = Space.L))
                }
                session != null -> Arm(if (arrived) "Fahrt ansehen" else "Weiterfahren", { onRide(session.session.sessionId) }, above = way)
                else -> Arm(if (ready != null) "Route ansehen" else "Route planen", { onTab(Tab.PLAN) }, above = way)
            }
        },
    ) {
        ScreenHeader("Der Wegweiser") { IconAction(WegweiserIcons.Settings, "Einstellungen", onSettings) }
        if (session != null) {
            Box(Modifier.fillMaxWidth().line(Segment.NONE, Segment.FAINT, Node.PLUS).padding(start = CONTENT_START - Space.S, end = CONTENT_END)) {
                Box(Modifier.heightIn(min = Touch.Ride).press(RoundedCornerShape(Radius.Control)) { onTab(Tab.PLAN) }.padding(horizontal = Space.S), Alignment.CenterStart) {
                    Strong("Nächste Route planen")
                }
            }
            LineRow(Segment.FAINT, below = way, node = Node.GOAL, nodeY = 40.dp) {
                Gap(28.dp)
                if (arrived) {
                    Strong("Ziel erreicht", size = Type.Title, color = Palette.Volt)
                } else {
                    when (hint) {
                        is RideHint.OffRoute -> Strong("Neben der Route", color = Palette.Amber)
                        RideHint.SignalLost -> Strong("Kein GPS-Signal")
                        else -> Note("Fahrt läuft")
                    }
                    BigValue(RideState.remainingLabel, Digits.Fact, Modifier.padding(top = Space.M, bottom = Space.L), live = true)
                    Body(RideState.remainingCaption(stale))
                }
                // Am Ziel gibt es nichts mehr zu verlieren, dort entfällt die Rückfrage wie beim Fahren.
                if (!confirmEnd) {
                    OutlineAction(
                        "Fahrt beenden",
                        { if (arrived) RideState.stopNavigation(context) else { view.feel(Cue.CONFIRM_END); confirmEnd = true } },
                        Modifier.padding(top = Space.L),
                    )
                }
                Gap(Space.XL)
            }
        } else if (ready != null) {
            LineRow(Segment.NONE, below = way, node = Node.GOAL, nodeY = FIRST_NODE_Y) {
                Gap(28.dp)
                Strong("Deine Route ist bereit", size = Type.Title)
                BigValue(Format.metric(ready.metrics.distanceM, Format::distance), Digits.Fact, Modifier.padding(top = Space.XL, bottom = Space.L))
                Body("Dauer " + Format.metric(ready.metrics.durationS, Format::duration))
                Gap(Space.XL)
            }
        } else {
            LineRow(Segment.NONE, below = way, node = Node.GOAL_OPEN, nodeY = FIRST_NODE_Y) {
                Heading("Wohin geht es?", Modifier.padding(top = 20.dp, bottom = Space.XL), size = Type.Statement)
            }
        }
        if (!archive.isNullOrEmpty()) {
            LineRow(way) { Note("Zuletzt", Modifier.padding(top = Space.S)) }
            archive.take(2).forEach {
                LineRow(way, node = it.type.node(), minHeight = 60.dp) {
                    Strong(it.type.title())
                    Note("${Format.day(it.savedAtMs, System.currentTimeMillis())}, ${Format.time(it.savedAtMs)}")
                }
            }
        }
        LineRow(way, Modifier.weight(1f)) { Gap(Space.M) }
        ToolRow(WegweiserIcons.Microphone, "Sprechen", speech, listen, active = listening?.isActive == true && speech == LISTENING, line = way)
        ToolRow(WegweiserIcons.Bluetooth, "E-Bike suchen", bike, searchBike, active = bike == SEARCHING, line = way, below = pageEnd(way))
    }
}

private const val LISTENING = "Ich höre zu"
private const val SEARCHING = "Suche läuft"
private const val BIKE_SEARCH_MS = 15_000L

internal fun ArchiveType.title(): String = if (this == ArchiveType.RIDE) "Fahrt" else "Geplante Route"

/** Gefahren = gefüllt, geplant = offen. */
internal fun ArchiveType.node(): Node = if (this == ArchiveType.RIDE) Node.DISC else Node.RING
